/*
 * rmx_ebpf_monitor.c — Standalone ARM64 eBPF loader & ringbuf JSON streamer
 *
 * Works identically inside:
 *   - PC QEMU GKI 6.6 virtual lab (RMX3771 real kernel Image)
 *   - Real Realme 11 Pro 5G (RMX3771, Android 15, KernelSU root)
 *
 * Strictly read-only kernel observation via BPF_PROG_TYPE_TRACEPOINT / KPROBE + RINGBUF.
 * Closing FDs on exit automatically detaches & unloads all eBPF programs.
 */

#define _GNU_SOURCE
#include <arpa/inet.h>
#include <dirent.h>
#include <elf.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/bpf.h>
#include <linux/perf_event.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/epoll.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/resource.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <sys/utsname.h>
#include <time.h>
#include <unistd.h>

#include "ebpf_events.h"
#include "monitor_bpf_obj.h"

#ifndef __NR_bpf
#define __NR_bpf 280
#endif

#ifndef __NR_perf_event_open
#define __NR_perf_event_open 241
#endif

#ifndef BPF_RINGBUF_BUSY_BIT
#define BPF_RINGBUF_BUSY_BIT    (1U << 31)
#define BPF_RINGBUF_DISCARD_BIT (1U << 30)
#define BPF_RINGBUF_HDR_SZ      8
#endif

#define RINGBUF_SIZE (256 * 1024)

static volatile sig_atomic_t g_stop = 0;

static void on_signal(int sig) {
    (void)sig;
    g_stop = 1;
}

static int sys_bpf(enum bpf_cmd cmd, union bpf_attr *attr, unsigned int size) {
    return (int)syscall(__NR_bpf, cmd, attr, size);
}

static int sys_perf_event_open(struct perf_event_attr *attr, pid_t pid,
                               int cpu, int group_fd, unsigned long flags) {
    return (int)syscall(__NR_perf_event_open, attr, pid, cpu, group_fd, flags);
}

static int bpf_create_map(enum bpf_map_type type, uint32_t key_sz,
                          uint32_t val_sz, uint32_t max_entries, const char *name) {
    union bpf_attr attr;
    memset(&attr, 0, sizeof(attr));
    attr.map_type = type;
    attr.key_size = key_sz;
    attr.value_size = val_sz;
    attr.max_entries = max_entries;
    if (name) {
        strncpy(attr.map_name, name, sizeof(attr.map_name) - 1);
    }
    return sys_bpf(BPF_MAP_CREATE, &attr, sizeof(attr));
}

static int bpf_map_update_u32(int map_fd, uint32_t key, uint32_t value) {
    union bpf_attr attr;
    memset(&attr, 0, sizeof(attr));
    attr.map_fd = (uint32_t)map_fd;
    attr.key = (uint64_t)(uintptr_t)&key;
    attr.value = (uint64_t)(uintptr_t)&value;
    attr.flags = BPF_ANY;
    return sys_bpf(BPF_MAP_UPDATE_ELEM, &attr, sizeof(attr));
}

static int bpf_map_insert_new(int map_fd, const void *key, const void *value) {
    union bpf_attr attr;
    memset(&attr, 0, sizeof(attr));
    attr.map_fd = (uint32_t)map_fd;
    attr.key = (uint64_t)(uintptr_t)key;
    attr.value = (uint64_t)(uintptr_t)value;
    attr.flags = BPF_NOEXIST;
    return sys_bpf(BPF_MAP_UPDATE_ELEM, &attr, sizeof(attr));
}

static int bpf_map_delete(int map_fd, const void *key) {
    union bpf_attr attr;
    memset(&attr, 0, sizeof(attr));
    attr.map_fd = (uint32_t)map_fd;
    attr.key = (uint64_t)(uintptr_t)key;
    return sys_bpf(BPF_MAP_DELETE_ELEM, &attr, sizeof(attr));
}

static int bpf_load_prog(enum bpf_prog_type type, const struct bpf_insn *insns, size_t insn_cnt,
                         const char *prog_name) {
    static char log_buf[65536];
    union bpf_attr attr;
    memset(&attr, 0, sizeof(attr));
    attr.prog_type = type;
    attr.insn_cnt = (uint32_t)insn_cnt;
    attr.insns = (uint64_t)(uintptr_t)insns;
    attr.license = (uint64_t)(uintptr_t)"GPL";
    attr.log_level = 1;
    attr.log_size = sizeof(log_buf);
    attr.log_buf = (uint64_t)(uintptr_t)log_buf;
    if (prog_name) {
        strncpy(attr.prog_name, prog_name, sizeof(attr.prog_name) - 1);
    }
    log_buf[0] = '\0';

    int fd = sys_bpf(BPF_PROG_LOAD, &attr, sizeof(attr));
    if (fd < 0) {
        fprintf(stderr, "[ebpf] BPF_PROG_LOAD(%s) failed: %s (errno=%d)\n",
                prog_name ? prog_name : "?", strerror(errno), errno);
        if (log_buf[0]) {
            fprintf(stderr, "--- VERIFIER LOG ---\n%s\n--------------------\n", log_buf);
        }
    }
    return fd;
}

struct map_fds {
    int events;
    int cfg;
    int udp_peers;
    int seen;
};

/* Parse ELF64 monitor.bpf.o, relocate map FDs, and load named section */
static int load_prog_from_elf(const uint8_t *elf, size_t elf_len, enum bpf_prog_type type,
                              const char *sec_name, const char *prog_name,
                              const struct map_fds *maps) {
    if (elf_len < sizeof(Elf64_Ehdr)) return -1;
    const Elf64_Ehdr *eh = (const Elf64_Ehdr *)elf;
    if (memcmp(eh->e_ident, ELFMAG, SELFMAG) != 0) return -1;

    const Elf64_Shdr *shdrs = (const Elf64_Shdr *)(elf + eh->e_shoff);
    const char *shstr = (const char *)(elf + shdrs[eh->e_shstrndx].sh_offset);

    int prog_idx = -1;
    int sym_idx = -1;
    int str_idx = -1;
    int rel_idx = -1;

    for (int i = 0; i < eh->e_shnum; i++) {
        const char *name = shstr + shdrs[i].sh_name;
        if (strcmp(name, sec_name) == 0) prog_idx = i;
        if (shdrs[i].sh_type == SHT_SYMTAB) {
            sym_idx = i;
            str_idx = (int)shdrs[i].sh_link;
        }
    }

    if (prog_idx < 0 || sym_idx < 0 || str_idx < 0) {
        fprintf(stderr, "[ebpf] ELF missing section %s or symtab\n", sec_name);
        return -1;
    }

    for (int i = 0; i < eh->e_shnum; i++) {
        if ((shdrs[i].sh_type == SHT_REL || shdrs[i].sh_type == SHT_RELA) &&
            (int)shdrs[i].sh_info == prog_idx) {
            rel_idx = i;
            break;
        }
    }

    size_t code_sz = shdrs[prog_idx].sh_size;
    if (code_sz == 0 || (code_sz % sizeof(struct bpf_insn)) != 0) {
        fprintf(stderr, "[ebpf] Invalid BPF section size %zu for %s\n", code_sz, sec_name);
        return -1;
    }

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
            uint32_t rtype = (uint32_t)ELF64_R_TYPE(rel->r_info);
            uint32_t rsym  = (uint32_t)ELF64_R_SYM(rel->r_info);
            if (rtype != 1) /* R_BPF_64_64 */
                continue;

            const char *sym_name = strtab + syms[rsym].st_name;
            int map_fd = -1;
            if (strcmp(sym_name, "map_events") == 0) map_fd = maps->events;
            else if (strcmp(sym_name, "map_cfg") == 0) map_fd = maps->cfg;
            else if (strcmp(sym_name, "map_udp_peers") == 0) map_fd = maps->udp_peers;
            else if (strcmp(sym_name, "map_seen") == 0) map_fd = maps->seen;
            else {
                fprintf(stderr, "[ebpf] Unknown map relocation symbol: %s\n", sym_name);
                free(insns);
                return -1;
            }

            size_t insn_idx = rel->r_offset / sizeof(struct bpf_insn);
            if (insn_idx + 1 >= code_sz / sizeof(struct bpf_insn)) {
                free(insns);
                return -1;
            }
            insns[insn_idx].src_reg = BPF_PSEUDO_MAP_FD;
            insns[insn_idx].imm = map_fd;
            insns[insn_idx + 1].imm = 0;
        }
    }

    int prog_fd = bpf_load_prog(type, insns, code_sz / sizeof(struct bpf_insn), prog_name);
    free(insns);
    return prog_fd;
}

static int read_tracepoint_id(const char *category, const char *name) {
    char path[256];
    const char *roots[] = {
        "/sys/kernel/tracing/events",
        "/sys/kernel/debug/tracing/events",
        NULL
    };
    for (int r = 0; roots[r]; r++) {
        snprintf(path, sizeof(path), "%s/%s/%s/id", roots[r], category, name);
        FILE *f = fopen(path, "r");
        if (f) {
            int id = -1;
            if (fscanf(f, "%d", &id) == 1 && id > 0) {
                fclose(f);
                return id;
            }
            fclose(f);
        }
    }
    fprintf(stderr, "[ebpf] Could not read tracepoint id for %s/%s\n", category, name);
    return -1;
}

static int attach_tracepoint(int prog_fd, const char *category, const char *name) {
    int tp_id = read_tracepoint_id(category, name);
    if (tp_id < 0) return -1;

    struct perf_event_attr pe;
    memset(&pe, 0, sizeof(pe));
    pe.type = PERF_TYPE_TRACEPOINT;
    pe.size = sizeof(pe);
    pe.config = (uint64_t)tp_id;
    pe.sample_period = 1;
    pe.wakeup_events = 1;

    int pfd = sys_perf_event_open(&pe, -1, 0, -1, PERF_FLAG_FD_CLOEXEC);
    if (pfd < 0) {
        fprintf(stderr, "[ebpf] perf_event_open(%s/%s, id=%d) failed: %s\n",
                category, name, tp_id, strerror(errno));
        return -1;
    }

    if (ioctl(pfd, PERF_EVENT_IOC_SET_BPF, prog_fd) < 0) {
        fprintf(stderr, "[ebpf] PERF_EVENT_IOC_SET_BPF(%s/%s) failed: %s\n",
                category, name, strerror(errno));
        close(pfd);
        return -1;
    }

    if (ioctl(pfd, PERF_EVENT_IOC_ENABLE, 0) < 0) {
        fprintf(stderr, "[ebpf] PERF_EVENT_IOC_ENABLE(%s/%s) failed: %s\n",
                category, name, strerror(errno));
        close(pfd);
        return -1;
    }

    return pfd;
}

static int attach_kprobe(int prog_fd, const char *func) {
    int type = -1;
    FILE *f = fopen("/sys/bus/event_source/devices/kprobe/type", "re");
    if (f) {
        if (fscanf(f, "%d", &type) != 1) type = -1;
        fclose(f);
    }
    if (type < 0) return -1;

    struct perf_event_attr pe;
    memset(&pe, 0, sizeof(pe));
    pe.type = (uint32_t)type;
    pe.size = sizeof(pe);
    pe.config1 = (uint64_t)(uintptr_t)func;
    pe.sample_period = 1;
    pe.wakeup_events = 1;

    /* One event is enough: the BPF program runs for hits on every CPU */
    int pfd = sys_perf_event_open(&pe, -1, 0, -1, PERF_FLAG_FD_CLOEXEC);
    if (pfd < 0) return -1;
    if (ioctl(pfd, PERF_EVENT_IOC_SET_BPF, prog_fd) < 0 || ioctl(pfd, PERF_EVENT_IOC_ENABLE, 0) < 0) {
        close(pfd);
        return -1;
    }
    return pfd;
}

/* The UDP programs use fixed android15-6.6 struct offsets */
static int kernel_is_6_6(void) {
    struct utsname u;
    return uname(&u) == 0 && strncmp(u.release, "6.6.", 4) == 0;
}

static void print_json_escaped(const char *s, size_t max_len) {
    putchar('"');
    for (size_t i = 0; i < max_len && s[i] != '\0'; i++) {
        unsigned char c = (unsigned char)s[i];
        if (c == '"' || c == '\\') {
            putchar('\\');
            putchar((char)c);
        } else if (c == '\n') {
            fputs("\\n", stdout);
        } else if (c == '\r') {
            fputs("\\r", stdout);
        } else if (c == '\t') {
            fputs("\\t", stdout);
        } else if (c >= 0x20 && c < 0x7f) {
            putchar((char)c);
        } else {
            printf("\\u%04x", c);
        }
    }
    putchar('"');
}

static const char *tcp_state_name(uint8_t st) {
    switch (st) {
        case 1: return "ESTABLISHED";
        case 2: return "SYN_SENT";
        case 3: return "SYN_RECV";
        case 4: return "FIN_WAIT1";
        case 5: return "FIN_WAIT2";
        case 6: return "TIME_WAIT";
        case 7: return "CLOSE";
        case 8: return "CLOSE_WAIT";
        case 9: return "LAST_ACK";
        case 10: return "LISTEN";
        case 11: return "CLOSING";
        default: return "OTHER";
    }
}

/* Decode RFC 1035 DNS QNAME wire format (\x03www\x06google\x03com\x00 -> www.google.com) */
static void decode_dns_qname(const uint8_t *wire, size_t wire_len, char *out, size_t out_sz) {
    size_t i = 0, o = 0;
    while (i < wire_len && o + 2 < out_sz) {
        uint8_t lbl = wire[i++];
        if (lbl == 0) break;
        if (lbl > 63 || i + lbl > wire_len) break;
        if (o > 0) out[o++] = '.';
        for (uint8_t j = 0; j < lbl && o + 1 < out_sz; j++) {
            uint8_t c = wire[i++];
            out[o++] = (c >= 0x20 && c < 0x7f) ? (char)c : '?';
        }
    }
    out[o] = '\0';
}

static void emit_event_json(const struct rmx_event *e) {
    const char *type_str = "unknown";
    if (e->type == EVT_OPENAT) type_str = "openat";
    else if (e->type == EVT_EXEC) type_str = "exec";
    else if (e->type == EVT_NET_TCP) type_str = "net_tcp";
    else if (e->type == EVT_NET_UDP) type_str = "net_udp";
    else if (e->type == EVT_DNS) type_str = "dns";

    printf("{\"ts_ns\":%llu,\"type\":\"%s\",\"pid\":%u,\"uid\":%u,\"comm\":",
           (unsigned long long)e->ts_ns, type_str, e->pid, e->uid);
    print_json_escaped(e->comm, sizeof(e->comm));

    if (e->type == EVT_OPENAT || e->type == EVT_EXEC) {
        fputs(",\"path\":", stdout);
        print_json_escaped(e->path, sizeof(e->path));
        if (e->type == EVT_OPENAT) {
            printf(",\"flags\":%u", e->extra);
        }
    } else if (e->type == EVT_NET_TCP) {
        char sip[INET6_ADDRSTRLEN] = {0};
        char dip[INET6_ADDRSTRLEN] = {0};
        if (e->family == AF_INET) {
            inet_ntop(AF_INET, e->saddr, sip, sizeof(sip));
            inet_ntop(AF_INET, e->daddr, dip, sizeof(dip));
        } else if (e->family == AF_INET6) {
            inet_ntop(AF_INET6, e->saddr, sip, sizeof(sip));
            inet_ntop(AF_INET6, e->daddr, dip, sizeof(dip));
        }
        printf(",\"family\":\"%s\",\"saddr\":\"%s\",\"sport\":%u,"
               "\"daddr\":\"%s\",\"dport\":%u,\"oldstate\":\"%s\",\"newstate\":\"%s\"",
               e->family == AF_INET ? "ipv4" : "ipv6",
               sip, (unsigned)e->sport,
               dip, (unsigned)e->dport,
               tcp_state_name(e->oldstate),
               tcp_state_name(e->newstate));
    } else if (e->type == EVT_NET_UDP || e->type == EVT_DNS) {
        char dip[INET6_ADDRSTRLEN] = {0};
        if (e->family == AF_INET) {
            inet_ntop(AF_INET, e->daddr, dip, sizeof(dip));
        } else if (e->family == AF_INET6) {
            inet_ntop(AF_INET6, e->daddr, dip, sizeof(dip));
        }
        printf(",\"family\":\"%s\",\"daddr\":\"%s\",\"dport\":%u,\"bytes\":%u",
               e->family == AF_INET ? "ipv4" : "ipv6",
               dip, (unsigned)e->dport, e->extra);
        if (e->type == EVT_DNS) {
            char domain[112] = {0};
            decode_dns_qname((const uint8_t *)e->path, 96, domain, sizeof(domain));
            fputs(",\"domain\":", stdout);
            print_json_escaped(domain, sizeof(domain));
        }
    }

    fputs("}\n", stdout);
    fflush(stdout);
}

/* ---- Snapshot of connections that were already open before the probes were attached ---- */

#define MAX_SNAPSHOT_SOCKS 1024

struct open_sock {
    unsigned long inode;
    uint32_t uid;
    uint16_t family;
    uint16_t sport;
    uint16_t dport;
    uint8_t  is_udp;
    uint8_t  done;
    uint8_t  saddr[16];
    uint8_t  daddr[16];
};

/* /proc/net prints each 32-bit address word in host byte order; storing it back restores wire order */
static int parse_proc_addr(const char *hex, uint16_t family, uint8_t out[16]) {
    int words = family == AF_INET ? 1 : 4;
    memset(out, 0, 16);
    if (strlen(hex) != (size_t)words * 8) return -1;
    for (int i = 0; i < words; i++) {
        uint32_t w;
        if (sscanf(hex + i * 8, "%8x", &w) != 1) return -1;
        memcpy(out + i * 4, &w, 4);
    }
    return 0;
}

static int is_local_addr(const struct open_sock *s) {
    static const uint8_t v4mapped_loop[13] = {0,0,0,0,0,0,0,0,0,0,0xff,0xff,127};
    static const uint8_t v6loop[16] = {0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,1};
    if (s->family == AF_INET) return s->daddr[0] == 127;
    return memcmp(s->daddr, v4mapped_loop, 13) == 0 || memcmp(s->daddr, v6loop, 16) == 0;
}

static size_t read_proc_net(const char *path, uint16_t family, int is_udp, uint32_t filter_uid,
                            struct open_sock *out, size_t n, size_t cap) {
    FILE *f = fopen(path, "re");
    if (!f) return n;
    char line[512];
    while (n < cap && fgets(line, sizeof(line), f)) {
        char lhex[33], rhex[33];
        unsigned lport, rport, state, uid;
        unsigned long inode;
        if (sscanf(line, " %*d: %32[0-9A-Fa-f]:%x %32[0-9A-Fa-f]:%x %x %*s %*s %*s %u %*d %lu",
                   lhex, &lport, rhex, &rport, &state, &uid, &inode) != 7)
            continue;
        if (state != 1 || rport == 0 || inode == 0) continue; /* 1 = ESTABLISHED / connected UDP */
        if (filter_uid != FILTER_UID_ALL && uid != filter_uid) continue;
        struct open_sock *s = &out[n];
        memset(s, 0, sizeof(*s));
        if (parse_proc_addr(lhex, family, s->saddr) || parse_proc_addr(rhex, family, s->daddr)) continue;
        s->inode = inode;
        s->uid = uid;
        s->family = family;
        s->sport = (uint16_t)lport;
        s->dport = (uint16_t)rport;
        s->is_udp = (uint8_t)is_udp;
        if (!is_local_addr(s)) n++;
    }
    fclose(f);
    return n;
}

static unsigned long fd_socket_inode(const char *path) {
    char link[64];
    unsigned long inode = 0;
    ssize_t len = readlink(path, link, sizeof(link) - 1);
    if (len <= 0) return 0;
    link[len] = '\0';
    return sscanf(link, "socket:[%lu]", &inode) == 1 ? inode : 0;
}

static void emit_open_sock(const struct open_sock *s, uint32_t pid) {
    struct rmx_event e;
    struct timespec ts;
    char path[64];
    memset(&e, 0, sizeof(e));
    clock_gettime(CLOCK_MONOTONIC, &ts);
    e.ts_ns = (uint64_t)ts.tv_sec * 1000000000ULL + (uint64_t)ts.tv_nsec;
    e.type = s->is_udp ? EVT_NET_UDP : EVT_NET_TCP;
    e.pid = pid;
    e.uid = s->uid;
    e.family = s->family;
    e.sport = s->sport;
    e.dport = s->dport;
    e.oldstate = e.newstate = 1;
    memcpy(e.saddr, s->saddr, 16);
    memcpy(e.daddr, s->daddr, 16);
    snprintf(path, sizeof(path), "/proc/%u/comm", pid);
    FILE *f = fopen(path, "re");
    if (f) {
        if (fgets(e.comm, sizeof(e.comm), f)) e.comm[strcspn(e.comm, "\n")] = '\0';
        fclose(f);
    }
    emit_event_json(&e);
}

/*
 * Lists connections opened before we started. In the syscall fallback (fd_udp_peers >= 0) it also seeds
 * the peer map, because those probes only learn a UDP peer from connect(). Runs after the probes are
 * attached: BPF_NOEXIST keeps any fresher peer they already recorded.
 */
static size_t snapshot_open_sockets(int fd_udp_peers, uint32_t mask, uint32_t filter_uid) {
    struct open_sock *socks = calloc(MAX_SNAPSHOT_SOCKS, sizeof(*socks));
    if (!socks) return 0;
    size_t n = 0, found = 0;
    if (mask & MASK_UDP) {
        n = read_proc_net("/proc/net/udp", AF_INET, 1, filter_uid, socks, n, MAX_SNAPSHOT_SOCKS);
        n = read_proc_net("/proc/net/udp6", AF_INET6, 1, filter_uid, socks, n, MAX_SNAPSHOT_SOCKS);
    }
    if (mask & MASK_NET) {
        n = read_proc_net("/proc/net/tcp", AF_INET, 0, filter_uid, socks, n, MAX_SNAPSHOT_SOCKS);
        n = read_proc_net("/proc/net/tcp6", AF_INET6, 0, filter_uid, socks, n, MAX_SNAPSHOT_SOCKS);
    }

    DIR *proc = n ? opendir("/proc") : NULL;
    struct dirent *pe;
    while (proc && !g_stop && (pe = readdir(proc))) {
        char *end;
        unsigned long pid = strtoul(pe->d_name, &end, 10);
        if (pid == 0 || *end || pid == (unsigned long)getpid()) continue;

        char path[96];
        struct stat st;
        snprintf(path, sizeof(path), "/proc/%lu", pid);
        if (filter_uid != FILTER_UID_ALL && (stat(path, &st) != 0 || st.st_uid != filter_uid)) continue;

        snprintf(path, sizeof(path), "/proc/%lu/fd", pid);
        DIR *fds = opendir(path);
        struct dirent *fe;
        while (fds && (fe = readdir(fds))) {
            unsigned long fd = strtoul(fe->d_name, &end, 10);
            if (end == fe->d_name || *end) continue;
            snprintf(path, sizeof(path), "/proc/%lu/fd/%lu", pid, fd);
            unsigned long inode = fd_socket_inode(path);
            if (!inode) continue;
            for (size_t i = 0; i < n; i++) {
                struct open_sock *s = &socks[i];
                if (s->inode != inode) continue;
                if (s->is_udp && fd_udp_peers >= 0) {
                    uint64_t key = ((uint64_t)pid << 32) | (uint32_t)fd;
                    struct udp_peer_val v;
                    memset(&v, 0, sizeof(v));
                    v.family = s->family;
                    v.dport = s->dport;
                    memcpy(v.daddr, s->daddr, 16);
                    /* Drop the entry again if the fd was closed or reused while we were looking */
                    if (bpf_map_insert_new(fd_udp_peers, &key, &v) == 0 && fd_socket_inode(path) != inode)
                        bpf_map_delete(fd_udp_peers, &key);
                }
                if (!s->done) {
                    s->done = 1;
                    found++;
                    emit_open_sock(s, (uint32_t)pid);
                }
                break;
            }
        }
        if (fds) closedir(fds);
    }
    if (proc) closedir(proc);
    free(socks);
    return found;
}

/*
 * Preferred sources. raw_syscalls/sys_enter does not fire for apps that KernelSU excludes from syscall
 * tracing, so it only serves the mask bits whose probes below could not be attached.
 */
struct probe {
    uint32_t mask;
    int only_6_6;
    const char *category; /* tracepoint category, NULL = kprobe */
    const char *name;
    const char *section;
    int prog_fd;
    int perf_fd;
};

static struct probe g_probes[] = {
    {MASK_UDP, 1, NULL, "udp_sendmsg", "kprobe/udp_sendmsg", -1, -1},
    {MASK_UDP, 1, NULL, "udpv6_sendmsg", "kprobe/udpv6_sendmsg", -1, -1},
    {MASK_OPENAT, 0, NULL, "do_filp_open", "kprobe/do_filp_open", -1, -1},
    {MASK_EXEC, 0, "sched", "sched_process_exec", "tp/sched/sched_process_exec", -1, -1},
};
#define PROBE_COUNT (sizeof(g_probes) / sizeof(g_probes[0]))

static void detach_probes(uint32_t mask) {
    for (size_t i = 0; i < PROBE_COUNT; i++) {
        struct probe *p = &g_probes[i];
        if (!(p->mask & mask)) continue;
        if (p->perf_fd >= 0) close(p->perf_fd);
        if (p->prog_fd >= 0) close(p->prog_fd);
        p->perf_fd = p->prog_fd = -1;
    }
}

/* Returns the mask bits that are fully covered; a partly attached group is undone */
static uint32_t attach_probes(uint32_t mask, const struct map_fds *maps) {
    uint32_t failed = 0;
    for (size_t i = 0; i < PROBE_COUNT; i++) {
        struct probe *p = &g_probes[i];
        if (!(p->mask & mask) || (p->mask & failed)) continue;
        if (!p->only_6_6 || kernel_is_6_6()) {
            p->prog_fd = load_prog_from_elf(monitor_bpf_obj, sizeof(monitor_bpf_obj),
                                            p->category ? BPF_PROG_TYPE_TRACEPOINT : BPF_PROG_TYPE_KPROBE,
                                            p->section, p->name, maps);
            if (p->prog_fd >= 0)
                p->perf_fd = p->category ? attach_tracepoint(p->prog_fd, p->category, p->name)
                                         : attach_kprobe(p->prog_fd, p->name);
        }
        if (p->perf_fd < 0) {
            fprintf(stderr, "[ebpf] %s unavailable, falling back to syscall tracing\n", p->name);
            failed |= p->mask;
        }
    }
    detach_probes(failed);
    return mask & ~failed & (MASK_UDP | MASK_OPENAT | MASK_EXEC);
}

static uint64_t monotonic_sec(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec;
}

int main(int argc, char **argv) {
    uint32_t enable_mask = MASK_ALL;
    uint32_t filter_uid = FILTER_UID_ALL;
    uint32_t no_noisy = 1;
    uint64_t max_count = 0;
    uint64_t max_duration = 0;

    for (int i = 1; i < argc; i++) {
        if (strcmp(argv[i], "--mask") == 0 && i + 1 < argc) {
            enable_mask = (uint32_t)strtoul(argv[++i], NULL, 0);
        } else if (strcmp(argv[i], "--uid") == 0 && i + 1 < argc) {
            filter_uid = (uint32_t)strtoul(argv[++i], NULL, 0);
        } else if (strcmp(argv[i], "--all-paths") == 0) {
            no_noisy = 0;
        } else if (strcmp(argv[i], "--no-noisy") == 0) {
            no_noisy = 1;
        } else if (strcmp(argv[i], "--count") == 0 && i + 1 < argc) {
            max_count = strtoull(argv[++i], NULL, 0);
        } else if (strcmp(argv[i], "--duration") == 0 && i + 1 < argc) {
            max_duration = strtoull(argv[++i], NULL, 0);
        } else if (strcmp(argv[i], "--help") == 0 || strcmp(argv[i], "-h") == 0) {
            fprintf(stderr,
                "Usage: %s [--mask 1..15] [--uid N] [--all-paths|--no-noisy] [--count N] [--duration SEC]\n"
                "  mask bits: 1=openat, 2=exec, 4=net_tcp, 8=udp+dns (default 15=all)\n", argv[0]);
            return 0;
        }
    }

    signal(SIGINT, on_signal);
    signal(SIGTERM, on_signal);
    signal(SIGPIPE, on_signal);

    /* Raise memlock limit for BPF maps/progs */
    struct rlimit rl = { RLIM_INFINITY, RLIM_INFINITY };
    setrlimit(RLIMIT_MEMLOCK, &rl);

    int fd_events = bpf_create_map(BPF_MAP_TYPE_RINGBUF, 0, 0, RINGBUF_SIZE, "rmx_events");
    if (fd_events < 0) {
        fprintf(stderr, "[ebpf] Failed to create ringbuf map: %s\n", strerror(errno));
        return 1;
    }

    int fd_cfg = bpf_create_map(BPF_MAP_TYPE_ARRAY, sizeof(uint32_t), sizeof(uint32_t),
                                CFG_MAX_ENTRIES, "rmx_cfg");
    if (fd_cfg < 0) {
        fprintf(stderr, "[ebpf] Failed to create cfg map: %s\n", strerror(errno));
        close(fd_events);
        return 1;
    }

    int fd_udp_peers = bpf_create_map(BPF_MAP_TYPE_LRU_HASH, sizeof(uint64_t),
                                      sizeof(struct udp_peer_val), 2048, "rmx_udp_peers");
    if (fd_udp_peers < 0) {
        fprintf(stderr, "[ebpf] Failed to create udp_peers map: %s\n", strerror(errno));
        close(fd_cfg);
        close(fd_events);
        return 1;
    }

    int fd_seen = bpf_create_map(BPF_MAP_TYPE_LRU_HASH, sizeof(uint64_t), sizeof(uint64_t),
                                 4096, "rmx_seen");
    if (fd_seen < 0) {
        fprintf(stderr, "[ebpf] Failed to create seen map: %s\n", strerror(errno));
        close(fd_udp_peers);
        close(fd_cfg);
        close(fd_events);
        return 1;
    }
    const struct map_fds maps = {fd_events, fd_cfg, fd_udp_peers, fd_seen};

    bpf_map_update_u32(fd_cfg, CFG_SELF_PID, (uint32_t)getpid());
    bpf_map_update_u32(fd_cfg, CFG_ENABLE_MASK, enable_mask);
    bpf_map_update_u32(fd_cfg, CFG_FILTER_UID, filter_uid);
    bpf_map_update_u32(fd_cfg, CFG_NO_NOISY, no_noisy);

    int prog_sys = -1, prog_net = -1;
    int perf_sys = -1, perf_net = -1;
    /* The syscall program must not report again what the probes already cover */
    uint32_t covered = attach_probes(enable_mask, &maps);
    uint32_t sys_mask = enable_mask & ~covered;
    int loaded_progs = 0;
    for (size_t i = 0; i < PROBE_COUNT; i++)
        if (g_probes[i].perf_fd >= 0) loaded_progs++;
    bpf_map_update_u32(fd_cfg, CFG_ENABLE_MASK, sys_mask);

    if (sys_mask & (MASK_OPENAT | MASK_EXEC | MASK_UDP)) {
        prog_sys = load_prog_from_elf(monitor_bpf_obj, sizeof(monitor_bpf_obj), BPF_PROG_TYPE_TRACEPOINT,
                                      "tp/raw_syscalls/sys_enter", "rmx_sys_enter", &maps);
        if (prog_sys < 0) goto cleanup;
        perf_sys = attach_tracepoint(prog_sys, "raw_syscalls", "sys_enter");
        if (perf_sys < 0) goto cleanup;
        loaded_progs++;
    }

    if (enable_mask & MASK_NET) {
        prog_net = load_prog_from_elf(monitor_bpf_obj, sizeof(monitor_bpf_obj), BPF_PROG_TYPE_TRACEPOINT,
                                      "tp/sock/inet_sock_set_state", "rmx_inet_state", &maps);
        if (prog_net < 0) goto cleanup;
        perf_net = attach_tracepoint(prog_net, "sock", "inet_sock_set_state");
        if (perf_net < 0) goto cleanup;
        loaded_progs++;
    }

    long page_sz = sysconf(_SC_PAGESIZE);
    if (page_sz <= 0) page_sz = 4096;

    void *cons_page = mmap(NULL, (size_t)page_sz, PROT_READ | PROT_WRITE, MAP_SHARED, fd_events, 0);
    if (cons_page == MAP_FAILED) {
        fprintf(stderr, "[ebpf] mmap consumer page failed: %s\n", strerror(errno));
        goto cleanup;
    }

    size_t data_map_sz = (size_t)page_sz + 2 * (size_t)RINGBUF_SIZE;
    void *prod_page = mmap(NULL, data_map_sz, PROT_READ, MAP_SHARED, fd_events, (off_t)page_sz);
    if (prod_page == MAP_FAILED) {
        fprintf(stderr, "[ebpf] mmap producer+data failed: %s\n", strerror(errno));
        munmap(cons_page, (size_t)page_sz);
        goto cleanup;
    }

    unsigned long *cons_pos_ptr = (unsigned long *)cons_page;
    unsigned long *prod_pos_ptr = (unsigned long *)prod_page;
    uint8_t *ring_data = (uint8_t *)prod_page + page_sz;
    uint64_t ring_mask = RINGBUF_SIZE - 1;

    int epfd = epoll_create1(EPOLL_CLOEXEC);
    struct epoll_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.events = EPOLLIN;
    ev.data.fd = fd_events;
    epoll_ctl(epfd, EPOLL_CTL_ADD, fd_events, &ev);

    int has_btf = (access("/sys/kernel/btf/vmlinux", R_OK) == 0);
    printf("{\"status\":\"ready\",\"pid\":%d,\"progs\":%d,\"mask\":%u,\"btf\":%s,\"fallback\":%u}\n",
           (int)getpid(), loaded_progs, enable_mask, has_btf ? "true" : "false",
           sys_mask & (MASK_UDP | MASK_OPENAT | MASK_EXEC));
    fflush(stdout);

    uint64_t start_sec = monotonic_sec();
    uint64_t emitted = snapshot_open_sockets((sys_mask & MASK_UDP) ? fd_udp_peers : -1, enable_mask, filter_uid);

    while (!g_stop) {
        if (max_duration > 0 && (monotonic_sec() - start_sec) >= max_duration)
            break;

        struct epoll_event events_out[4];
        int n = epoll_wait(epfd, events_out, 4, 200);
        if (n < 0) {
            if (errno == EINTR) continue;
            break;
        }

        unsigned long cons_pos = __atomic_load_n(cons_pos_ptr, __ATOMIC_ACQUIRE);
        unsigned long prod_pos = __atomic_load_n(prod_pos_ptr, __ATOMIC_ACQUIRE);

        while (cons_pos < prod_pos) {
            uint32_t *hdr = (uint32_t *)(ring_data + (cons_pos & ring_mask));
            uint32_t len = __atomic_load_n(hdr, __ATOMIC_ACQUIRE);
            if (len & BPF_RINGBUF_BUSY_BIT)
                break;

            uint32_t rec_len = len & ~(BPF_RINGBUF_BUSY_BIT | BPF_RINGBUF_DISCARD_BIT);
            uint32_t total_len = ((BPF_RINGBUF_HDR_SZ + rec_len + 7U) & ~7U);

            if (!(len & BPF_RINGBUF_DISCARD_BIT) && rec_len >= sizeof(struct rmx_event)) {
                const struct rmx_event *re = (const struct rmx_event *)((const uint8_t *)hdr + BPF_RINGBUF_HDR_SZ);
                emit_event_json(re);
                emitted++;
            }

            cons_pos += total_len;
            __atomic_store_n(cons_pos_ptr, cons_pos, __ATOMIC_RELEASE);

            if (max_count > 0 && emitted >= max_count) {
                g_stop = 1;
                break;
            }
        }
    }

    printf("{\"status\":\"stopped\",\"emitted\":%llu}\n", (unsigned long long)emitted);
    fflush(stdout);

    close(epfd);
    munmap(prod_page, data_map_sz);
    munmap(cons_page, (size_t)page_sz);

cleanup:
    detach_probes(MASK_ALL);
    if (perf_sys >= 0) close(perf_sys);
    if (perf_net >= 0) close(perf_net);
    if (prog_sys >= 0) close(prog_sys);
    if (prog_net >= 0) close(prog_net);
    if (fd_seen >= 0) close(fd_seen);
    if (fd_udp_peers >= 0) close(fd_udp_peers);
    if (fd_cfg >= 0) close(fd_cfg);
    if (fd_events >= 0) close(fd_events);
    return (loaded_progs > 0) ? 0 : 1;
}
