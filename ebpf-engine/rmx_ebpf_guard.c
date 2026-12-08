/*
 * rmx_ebpf_guard.c — Standalone ARM64 cgroup-eBPF Guard daemon
 *
 * Attaches guard_ingress & guard_egress via BPF_LINK_CREATE to /sys/fs/cgroup
 * (or custom --cgroup PATH for QEMU testing).
 *
 * Interactive stdin control protocol (line-based, instant O(1) kernel map updates):
 *   FG <uid>                        -> set current foreground app UID
 *   RULE <uid> <flags> <rate_bps>   -> upsert rule (flags: 1=block_bg, 2=block_always, 4=limit_fg)
 *   DEL <uid>                       -> remove rule for UID
 *   ENABLE <0|1>                    -> pause/resume guard without detaching
 *   SELF <uid>                      -> protect own app UID
 *   QUIT                            -> cleanly detach and exit
 *
 * Emits 1-second JSON telemetry lines on stdout with live throughput & blocked/throttled bytes.
 */

#define _GNU_SOURCE
#include <elf.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/bpf.h>
#include <poll.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/resource.h>
#include <sys/syscall.h>
#include <time.h>
#include <unistd.h>

#include "guard_common.h"
#include "guard_bpf_obj.h"

#ifndef __NR_bpf
#define __NR_bpf 280
#endif

static volatile sig_atomic_t g_stop = 0;

static void on_signal(int sig) {
    (void)sig;
    g_stop = 1;
}

static int sys_bpf(enum bpf_cmd cmd, union bpf_attr *attr, unsigned int size) {
    return (int)syscall(__NR_bpf, cmd, attr, size);
}

static int bpf_create_map(enum bpf_map_type type, uint32_t key_sz,
                          uint32_t val_sz, uint32_t max_entries, const char *name) {
    union bpf_attr attr;
    memset(&attr, 0, sizeof(attr));
    attr.map_type = type;
    attr.key_size = key_sz;
    attr.value_size = val_sz;
    attr.max_entries = max_entries;
    if (name) strncpy(attr.map_name, name, sizeof(attr.map_name) - 1);
    return sys_bpf(BPF_MAP_CREATE, &attr, sizeof(attr));
}

static int bpf_map_update(int map_fd, const void *key, const void *val) {
    union bpf_attr attr;
    memset(&attr, 0, sizeof(attr));
    attr.map_fd = (uint32_t)map_fd;
    attr.key = (uint64_t)(uintptr_t)key;
    attr.value = (uint64_t)(uintptr_t)val;
    attr.flags = BPF_ANY;
    return sys_bpf(BPF_MAP_UPDATE_ELEM, &attr, sizeof(attr));
}

static int bpf_map_delete(int map_fd, const void *key) {
    union bpf_attr attr;
    memset(&attr, 0, sizeof(attr));
    attr.map_fd = (uint32_t)map_fd;
    attr.key = (uint64_t)(uintptr_t)key;
    return sys_bpf(BPF_MAP_DELETE_ELEM, &attr, sizeof(attr));
}

static int bpf_map_lookup(int map_fd, const void *key, void *val) {
    union bpf_attr attr;
    memset(&attr, 0, sizeof(attr));
    attr.map_fd = (uint32_t)map_fd;
    attr.key = (uint64_t)(uintptr_t)key;
    attr.value = (uint64_t)(uintptr_t)val;
    return sys_bpf(BPF_MAP_LOOKUP_ELEM, &attr, sizeof(attr));
}

static int bpf_load_cgroup_skb(const struct bpf_insn *insns, size_t insn_cnt,
                               enum bpf_attach_type attach_type, const char *prog_name) {
    static char log_buf[65536];
    union bpf_attr attr;
    memset(&attr, 0, sizeof(attr));
    attr.prog_type = BPF_PROG_TYPE_CGROUP_SKB;
    attr.expected_attach_type = attach_type;
    attr.insn_cnt = (uint32_t)insn_cnt;
    attr.insns = (uint64_t)(uintptr_t)insns;
    attr.license = (uint64_t)(uintptr_t)"GPL";
    attr.log_level = 1;
    attr.log_size = sizeof(log_buf);
    attr.log_buf = (uint64_t)(uintptr_t)log_buf;
    if (prog_name) strncpy(attr.prog_name, prog_name, sizeof(attr.prog_name) - 1);
    log_buf[0] = '\0';

    int fd = sys_bpf(BPF_PROG_LOAD, &attr, sizeof(attr));
    if (fd < 0) {
        fprintf(stderr, "[guard] BPF_PROG_LOAD(%s) failed: %s (errno=%d)\n",
                prog_name ? prog_name : "?", strerror(errno), errno);
        if (log_buf[0]) {
            fprintf(stderr, "--- VERIFIER LOG ---\n%s\n--------------------\n", log_buf);
        }
    }
    return fd;
}

static int attach_cgroup_prog(int prog_fd, int cgroup_fd, enum bpf_attach_type attach_type,
                              int *out_link_fd, int *out_used_legacy) {
    *out_link_fd = -1;
    *out_used_legacy = 0;

    /* 1. Try modern BPF_LINK_CREATE first (auto-detaches on FD close) */
    union bpf_attr attr;
    memset(&attr, 0, sizeof(attr));
    attr.link_create.prog_fd = (uint32_t)prog_fd;
    attr.link_create.target_fd = (uint32_t)cgroup_fd;
    attr.link_create.attach_type = attach_type;
    attr.link_create.flags = 0;

    int link_fd = sys_bpf(BPF_LINK_CREATE, &attr, sizeof(attr));
    if (link_fd >= 0) {
        *out_link_fd = link_fd;
        return 0;
    }

    /* 2. Fallback: Android netd/oplus-netd already use BPF_F_ALLOW_MULTI on /sys/fs/cgroup */
    memset(&attr, 0, sizeof(attr));
    attr.target_fd = (uint32_t)cgroup_fd;
    attr.attach_bpf_fd = (uint32_t)prog_fd;
    attr.attach_type = attach_type;
    attr.attach_flags = BPF_F_ALLOW_MULTI;

    if (sys_bpf(BPF_PROG_ATTACH, &attr, sizeof(attr)) == 0) {
        *out_used_legacy = 1;
        return 0;
    }

    fprintf(stderr, "[guard] Both BPF_LINK_CREATE and BPF_PROG_ATTACH(type=%d) failed: %s (errno=%d)\n",
            (int)attach_type, strerror(errno), errno);
    return -1;
}

static void detach_cgroup_legacy(int prog_fd, int cgroup_fd, enum bpf_attach_type attach_type) {
    union bpf_attr attr;
    memset(&attr, 0, sizeof(attr));
    attr.target_fd = (uint32_t)cgroup_fd;
    attr.attach_bpf_fd = (uint32_t)prog_fd;
    attr.attach_type = attach_type;
    sys_bpf(BPF_PROG_DETACH, &attr, sizeof(attr));
}

static int load_guard_prog(const uint8_t *elf, size_t elf_len,
                           const char *sec_name, const char *prog_name,
                           enum bpf_attach_type attach_type,
                           int fd_state, int fd_rules, int fd_buckets, int fd_stats) {
    if (elf_len < sizeof(Elf64_Ehdr)) return -1;
    const Elf64_Ehdr *eh = (const Elf64_Ehdr *)elf;
    if (memcmp(eh->e_ident, ELFMAG, SELFMAG) != 0) return -1;

    const Elf64_Shdr *shdrs = (const Elf64_Shdr *)(elf + eh->e_shoff);
    const char *shstr = (const char *)(elf + shdrs[eh->e_shstrndx].sh_offset);

    int prog_idx = -1, sym_idx = -1, str_idx = -1, rel_idx = -1;
    for (int i = 0; i < eh->e_shnum; i++) {
        const char *name = shstr + shdrs[i].sh_name;
        if (strcmp(name, sec_name) == 0) prog_idx = i;
        if (shdrs[i].sh_type == SHT_SYMTAB) {
            sym_idx = i;
            str_idx = (int)shdrs[i].sh_link;
        }
    }
    if (prog_idx < 0 || sym_idx < 0 || str_idx < 0) return -1;

    for (int i = 0; i < eh->e_shnum; i++) {
        if ((shdrs[i].sh_type == SHT_REL || shdrs[i].sh_type == SHT_RELA) &&
            (int)shdrs[i].sh_info == prog_idx) {
            rel_idx = i;
            break;
        }
    }

    size_t code_sz = shdrs[prog_idx].sh_size;
    if (code_sz == 0 || (code_sz % sizeof(struct bpf_insn)) != 0) return -1;

    struct bpf_insn *insns = (struct bpf_insn *)malloc(code_sz);
    if (!insns) return -1;
    memcpy(insns, elf + shdrs[prog_idx].sh_offset, code_sz);

    if (rel_idx >= 0) {
        const Elf64_Sym *syms = (const Elf64_Sym *)(elf + shdrs[sym_idx].sh_offset);
        const char *strtab = (const char *)(elf + shdrs[str_idx].sh_offset);
        size_t ent_sz = shdrs[rel_idx].sh_entsize;
        size_t count = shdrs[rel_idx].sh_size / ent_sz;

        for (size_t i = 0; i < count; i++) {
            const Elf64_Rel *rel = (const Elf64_Rel *)(elf + shdrs[rel_idx].sh_offset + i * ent_sz);
            if ((uint32_t)ELF64_R_TYPE(rel->r_info) != 1) continue;
            const char *sym_name = strtab + syms[ELF64_R_SYM(rel->r_info)].st_name;

            int map_fd = -1;
            if (strcmp(sym_name, "map_state") == 0) map_fd = fd_state;
            else if (strcmp(sym_name, "map_rules") == 0) map_fd = fd_rules;
            else if (strcmp(sym_name, "map_buckets") == 0) map_fd = fd_buckets;
            else if (strcmp(sym_name, "map_stats") == 0) map_fd = fd_stats;
            else {
                fprintf(stderr, "[guard] Unknown relocation symbol: %s\n", sym_name);
                free(insns);
                return -1;
            }

            size_t insn_idx = rel->r_offset / sizeof(struct bpf_insn);
            insns[insn_idx].src_reg = BPF_PSEUDO_MAP_FD;
            insns[insn_idx].imm = map_fd;
            insns[insn_idx + 1].imm = 0;
        }
    }

    int pfd = bpf_load_cgroup_skb(insns, code_sz / sizeof(struct bpf_insn), attach_type, prog_name);
    free(insns);
    return pfd;
}

static uint64_t monotonic_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000ULL + (uint64_t)ts.tv_nsec / 1000000ULL;
}

/* Tracked rule UIDs in userspace so we can report per-UID stats cleanly */
static uint32_t g_tracked_uids[GUARD_MAX_RULES];
static uint64_t g_prev_passed[GUARD_MAX_RULES];
static int g_tracked_count = 0;

static void track_uid_add(uint32_t uid) {
    for (int i = 0; i < g_tracked_count; i++) {
        if (g_tracked_uids[i] == uid) return;
    }
    if (g_tracked_count < GUARD_MAX_RULES) {
        g_tracked_uids[g_tracked_count] = uid;
        g_prev_passed[g_tracked_count] = 0;
        g_tracked_count++;
    }
}

static void track_uid_del(uint32_t uid) {
    for (int i = 0; i < g_tracked_count; i++) {
        if (g_tracked_uids[i] == uid) {
            g_tracked_uids[i] = g_tracked_uids[g_tracked_count - 1];
            g_prev_passed[i] = g_prev_passed[g_tracked_count - 1];
            g_tracked_count--;
            return;
        }
    }
}

static void emit_stats_json(int fd_stats, uint32_t fg_uid) {
    printf("{\"type\":\"stats\",\"fg_uid\":%u,\"apps\":[", fg_uid);
    int first = 1;
    for (int i = 0; i < g_tracked_count; i++) {
        uint32_t uid = g_tracked_uids[i];
        struct guard_stats st;
        memset(&st, 0, sizeof(st));
        bpf_map_lookup(fd_stats, &uid, &st);
        uint64_t delta_bps = (st.passed_bytes >= g_prev_passed[i]) ? (st.passed_bytes - g_prev_passed[i]) : 0;
        g_prev_passed[i] = st.passed_bytes;

        if (!first) putchar(',');
        first = 0;
        printf("{\"uid\":%u,\"bps\":%llu,\"passed\":%llu,\"bg_dropped\":%llu,\"throttled\":%llu,"
               "\"bg_pkts\":%llu,\"thr_pkts\":%llu}",
               uid,
               (unsigned long long)delta_bps,
               (unsigned long long)st.passed_bytes,
               (unsigned long long)st.dropped_bg_bytes,
               (unsigned long long)st.throttled_bytes,
               (unsigned long long)st.dropped_bg_pkts,
               (unsigned long long)st.throttled_pkts);
    }
    fputs("]}\n", stdout);
    fflush(stdout);
}

int main(int argc, char **argv) {
    const char *cgroup_path = "/sys/fs/cgroup";
    uint64_t max_duration_ms = 0;

    for (int i = 1; i < argc; i++) {
        if (strcmp(argv[i], "--cgroup") == 0 && i + 1 < argc) {
            cgroup_path = argv[++i];
        } else if (strcmp(argv[i], "--duration") == 0 && i + 1 < argc) {
            max_duration_ms = strtoull(argv[++i], NULL, 0) * 1000ULL;
        }
    }

    signal(SIGINT, on_signal);
    signal(SIGTERM, on_signal);
    signal(SIGPIPE, on_signal);

    struct rlimit rl = { RLIM_INFINITY, RLIM_INFINITY };
    setrlimit(RLIMIT_MEMLOCK, &rl);

    int cgroup_fd = open(cgroup_path, O_RDONLY | O_DIRECTORY | O_CLOEXEC);
    if (cgroup_fd < 0) {
        fprintf(stderr, "[guard] Failed to open cgroup dir %s: %s\n", cgroup_path, strerror(errno));
        return 1;
    }

    int fd_state = bpf_create_map(BPF_MAP_TYPE_ARRAY, 4, 4, STATE_MAX_ENTRIES, "ks_g_state");
    int fd_rules = bpf_create_map(BPF_MAP_TYPE_HASH, 4, sizeof(struct guard_rule), GUARD_MAX_RULES, "ks_g_rules");
    int fd_buckets = bpf_create_map(BPF_MAP_TYPE_HASH, 4, sizeof(struct guard_bucket), GUARD_MAX_RULES, "ks_g_buck");
    int fd_stats = bpf_create_map(BPF_MAP_TYPE_HASH, 4, sizeof(struct guard_stats), GUARD_MAX_RULES, "ks_g_stats");

    if (fd_state < 0 || fd_rules < 0 || fd_buckets < 0 || fd_stats < 0) {
        fprintf(stderr, "[guard] Failed creating BPF maps: %s\n", strerror(errno));
        close(cgroup_fd);
        return 1;
    }

    uint32_t k_en = STATE_ENABLED, v_en = 1;
    bpf_map_update(fd_state, &k_en, &v_en);

    int prog_in = load_guard_prog(guard_bpf_obj, sizeof(guard_bpf_obj),
                                  "cgroup_skb/ingress", "ks_guard_in",
                                  BPF_CGROUP_INET_INGRESS,
                                  fd_state, fd_rules, fd_buckets, fd_stats);
    int prog_out = load_guard_prog(guard_bpf_obj, sizeof(guard_bpf_obj),
                                   "cgroup_skb/egress", "ks_guard_out",
                                   BPF_CGROUP_INET_EGRESS,
                                   fd_state, fd_rules, fd_buckets, fd_stats);

    int link_in = -1, link_out = -1;
    int legacy_in = 0, legacy_out = 0;
    int rc_in = -1, rc_out = -1;

    if (prog_in >= 0) rc_in = attach_cgroup_prog(prog_in, cgroup_fd, BPF_CGROUP_INET_INGRESS, &link_in, &legacy_in);
    if (prog_out >= 0) rc_out = attach_cgroup_prog(prog_out, cgroup_fd, BPF_CGROUP_INET_EGRESS, &link_out, &legacy_out);

    if (rc_in < 0 || rc_out < 0) {
        fprintf(stderr, "[guard] Failed to attach cgroup BPF programs\n");
        if (legacy_in) detach_cgroup_legacy(prog_in, cgroup_fd, BPF_CGROUP_INET_INGRESS);
        if (legacy_out) detach_cgroup_legacy(prog_out, cgroup_fd, BPF_CGROUP_INET_EGRESS);
        if (link_in >= 0) close(link_in);
        if (link_out >= 0) close(link_out);
        if (prog_in >= 0) close(prog_in);
        if (prog_out >= 0) close(prog_out);
        close(fd_stats); close(fd_buckets); close(fd_rules); close(fd_state);
        close(cgroup_fd);
        return 1;
    }

    printf("{\"status\":\"ready\",\"pid\":%d,\"cgroup\":\"%s\",\"mode\":\"%s\",\"links\":2}\n",
           (int)getpid(), cgroup_path, (legacy_in || legacy_out) ? "multi_attach" : "bpf_link");
    fflush(stdout);

    /* Non-blocking stdin line reader + 1-second stats ticker */
    fcntl(STDIN_FILENO, F_SETFL, fcntl(STDIN_FILENO, F_GETFL, 0) | O_NONBLOCK);
    char inbuf[2048];
    size_t inlen = 0;
    uint32_t cur_fg_uid = 0;
    uint64_t start_ms = monotonic_ms();
    uint64_t last_tick_ms = start_ms;

    while (!g_stop) {
        uint64_t now_ms = monotonic_ms();
        if (max_duration_ms > 0 && (now_ms - start_ms) >= max_duration_ms)
            break;

        struct pollfd pfd = { .fd = STDIN_FILENO, .events = POLLIN };
        int prc = poll(&pfd, 1, 250);
        if (prc > 0) {
            if (pfd.revents & POLLIN) {
                ssize_t n = read(STDIN_FILENO, inbuf + inlen, sizeof(inbuf) - 1 - inlen);
                if (n == 0) {
                    /* Parent closed stdin -> cleanly exit and auto-detach BPF links */
                    break;
                } else if (n > 0) {
                    inlen += (size_t)n;
                    inbuf[inlen] = '\0';
                    char *line = inbuf;
                    char *nl;
                    while ((nl = strchr(line, '\n')) != NULL) {
                        *nl = '\0';
                        unsigned int a = 0, b = 0, c = 0;
                        if (sscanf(line, "FG %u", &a) == 1) {
                            cur_fg_uid = a;
                            uint32_t k = STATE_FG_UID, v = a;
                            bpf_map_update(fd_state, &k, &v);
                        } else if (sscanf(line, "SELF %u", &a) == 1) {
                            uint32_t k = STATE_SELF_UID, v = a;
                            bpf_map_update(fd_state, &k, &v);
                        } else if (sscanf(line, "ENABLE %u", &a) == 1) {
                            uint32_t k = STATE_ENABLED, v = a ? 1U : 0U;
                            bpf_map_update(fd_state, &k, &v);
                        } else if (sscanf(line, "RULE %u %u %u", &a, &b, &c) == 3) {
                            uint32_t uid = a;
                            struct guard_rule r;
                            memset(&r, 0, sizeof(r));
                            r.flags = b;
                            r.fg_rate_bps = c;
                            r.burst_bytes = 0;
                            bpf_map_update(fd_rules, &uid, &r);
                            bpf_map_delete(fd_buckets, &uid); /* Reset token bucket on rate change */
                            track_uid_add(uid);
                        } else if (sscanf(line, "DEL %u", &a) == 1) {
                            uint32_t uid = a;
                            bpf_map_delete(fd_rules, &uid);
                            bpf_map_delete(fd_buckets, &uid);
                            track_uid_del(uid);
                        } else if (strncmp(line, "QUIT", 4) == 0) {
                            g_stop = 1;
                            break;
                        }
                        line = nl + 1;
                    }
                    size_t rem = strlen(line);
                    if (rem > 0 && line != inbuf) memmove(inbuf, line, rem);
                    inlen = rem;
                    inbuf[inlen] = '\0';
                }
            }
            if (pfd.revents & (POLLHUP | POLLERR)) {
                break;
            }
        }

        now_ms = monotonic_ms();
        if (now_ms - last_tick_ms >= 1000ULL) {
            emit_stats_json(fd_stats, cur_fg_uid);
            last_tick_ms = now_ms;
        }
    }

    emit_stats_json(fd_stats, cur_fg_uid);
    printf("{\"status\":\"stopped\"}\n");
    fflush(stdout);

    /* Cleanly detach both cgroup BPF programs */
    if (legacy_in) detach_cgroup_legacy(prog_in, cgroup_fd, BPF_CGROUP_INET_INGRESS);
    if (legacy_out) detach_cgroup_legacy(prog_out, cgroup_fd, BPF_CGROUP_INET_EGRESS);
    if (link_in >= 0) close(link_in);
    if (link_out >= 0) close(link_out);
    close(prog_in);
    close(prog_out);
    close(fd_stats);
    close(fd_buckets);
    close(fd_rules);
    close(fd_state);
    close(cgroup_fd);
    return 0;
}
