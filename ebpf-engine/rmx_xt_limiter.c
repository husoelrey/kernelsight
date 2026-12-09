/*
 * rmx_xt_limiter.c — Pins ks_xt_ratelimit BPF_PROG_TYPE_SOCKET_FILTER at /sys/fs/bpf/ks_limiter
 * and serves live stdin commands to configure per-slot exact byte-rate limits.
 *
 * Commands on stdin:
 *   SET <slot> <rate_bps> <burst_bytes>
 *   CLEAR <slot>
 *   QUIT
 *
 * Automatically unpins /sys/fs/bpf/ks_limiter on clean exit / SIGTERM / stdin EOF.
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
#include <sys/stat.h>
#include <sys/syscall.h>
#include <unistd.h>

#include "xt_limiter_common.h"
#include "ratelimit_bpf_obj.h"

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

static int bpf_obj_pin(int fd, const char *path) {
    unlink(path);
    union bpf_attr attr;
    memset(&attr, 0, sizeof(attr));
    attr.pathname = (uint64_t)(uintptr_t)path;
    attr.bpf_fd = (uint32_t)fd;
    return sys_bpf(BPF_OBJ_PIN, &attr, sizeof(attr));
}

static int load_socket_filter(const uint8_t *elf, size_t elf_len,
                              int fd_cfg, int fd_buckets) {
    if (elf_len < sizeof(Elf64_Ehdr)) return -1;
    const Elf64_Ehdr *eh = (const Elf64_Ehdr *)elf;
    const Elf64_Shdr *shdrs = (const Elf64_Shdr *)(elf + eh->e_shoff);
    const char *shstr = (const char *)(elf + shdrs[eh->e_shstrndx].sh_offset);

    int prog_idx = -1, sym_idx = -1, str_idx = -1, rel_idx = -1;
    for (int i = 0; i < eh->e_shnum; i++) {
        const char *name = shstr + shdrs[i].sh_name;
        if (strcmp(name, "socket") == 0) prog_idx = i;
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
            if (strcmp(sym_name, "map_cfg") == 0) map_fd = fd_cfg;
            else if (strcmp(sym_name, "map_buckets") == 0) map_fd = fd_buckets;
            else { free(insns); return -1; }
            size_t idx = rel->r_offset / sizeof(struct bpf_insn);
            insns[idx].src_reg = BPF_PSEUDO_MAP_FD;
            insns[idx].imm = map_fd;
            insns[idx + 1].imm = 0;
        }
    }

    static char log_buf[32768];
    union bpf_attr attr;
    memset(&attr, 0, sizeof(attr));
    attr.prog_type = BPF_PROG_TYPE_SOCKET_FILTER;
    attr.insn_cnt = (uint32_t)(code_sz / sizeof(struct bpf_insn));
    attr.insns = (uint64_t)(uintptr_t)insns;
    attr.license = (uint64_t)(uintptr_t)"GPL";
    attr.log_level = 1;
    attr.log_size = sizeof(log_buf);
    attr.log_buf = (uint64_t)(uintptr_t)log_buf;
    strncpy(attr.prog_name, "ks_xt_limit", sizeof(attr.prog_name) - 1);
    log_buf[0] = '\0';

    int fd = sys_bpf(BPF_PROG_LOAD, &attr, sizeof(attr));
    if (fd < 0) {
        fprintf(stderr, "[xt_limiter] BPF_PROG_LOAD failed: %s\n%s\n", strerror(errno), log_buf);
    }
    free(insns);
    return fd;
}

int main(int argc, char **argv) {
    const char *pin_path = XT_PIN_PATH;
    for (int i = 1; i < argc; i++) {
        if (strcmp(argv[i], "--pin") == 0 && i + 1 < argc) pin_path = argv[++i];
    }

    signal(SIGINT, on_signal);
    signal(SIGTERM, on_signal);
    signal(SIGPIPE, on_signal);

    struct rlimit rl = { RLIM_INFINITY, RLIM_INFINITY };
    setrlimit(RLIMIT_MEMLOCK, &rl);

    int fd_cfg = bpf_create_map(BPF_MAP_TYPE_ARRAY, 4, sizeof(struct xt_slot_cfg), XT_MAX_SLOTS, "ks_xt_cfg");
    int fd_buckets = bpf_create_map(BPF_MAP_TYPE_ARRAY, 4, sizeof(struct xt_slot_bucket), XT_MAX_SLOTS, "ks_xt_buck");
    if (fd_cfg < 0 || fd_buckets < 0) {
        fprintf(stderr, "[xt_limiter] map create failed: %s\n", strerror(errno));
        return 1;
    }

    int prog_fd = load_socket_filter(ratelimit_bpf_obj, sizeof(ratelimit_bpf_obj), fd_cfg, fd_buckets);
    if (prog_fd < 0) {
        close(fd_buckets); close(fd_cfg);
        return 1;
    }

    if (bpf_obj_pin(prog_fd, pin_path) < 0) {
        fprintf(stderr, "[xt_limiter] BPF_OBJ_PIN(%s) failed: %s\n", pin_path, strerror(errno));
        close(prog_fd); close(fd_buckets); close(fd_cfg);
        return 1;
    }
    chmod(pin_path, 0444);

    printf("{\"status\":\"ready\",\"pid\":%d,\"pin\":\"%s\"}\n", (int)getpid(), pin_path);
    fflush(stdout);

    fcntl(STDIN_FILENO, F_SETFL, fcntl(STDIN_FILENO, F_GETFL, 0) | O_NONBLOCK);
    char buf[1024];
    size_t len = 0;

    while (!g_stop) {
        struct pollfd pfd = { .fd = STDIN_FILENO, .events = POLLIN };
        int rc = poll(&pfd, 1, 300);
        if (rc > 0) {
            if (pfd.revents & POLLIN) {
                ssize_t n = read(STDIN_FILENO, buf + len, sizeof(buf) - 1 - len);
                if (n == 0) break;
                if (n > 0) {
                    len += (size_t)n;
                    buf[len] = '\0';
                    char *line = buf, *nl;
                    while ((nl = strchr(line, '\n')) != NULL) {
                        *nl = '\0';
                        unsigned int slot = 0, rate = 0, burst = 0;
                        if (sscanf(line, "SET %u %u %u", &slot, &rate, &burst) == 3 && slot > 0 && slot < XT_MAX_SLOTS) {
                            struct xt_slot_cfg c = { .rate_bps = rate, .burst_bytes = burst };
                            struct xt_slot_bucket b = { .last_ns = 0, .tokens = 0 };
                            bpf_map_update(fd_cfg, &slot, &c);
                            bpf_map_update(fd_buckets, &slot, &b);
                        } else if (sscanf(line, "CLEAR %u", &slot) == 1 && slot > 0 && slot < XT_MAX_SLOTS) {
                            struct xt_slot_cfg c = { 0, 0 };
                            bpf_map_update(fd_cfg, &slot, &c);
                        } else if (strncmp(line, "QUIT", 4) == 0) {
                            g_stop = 1;
                            break;
                        }
                        line = nl + 1;
                    }
                    size_t rem = strlen(line);
                    if (rem > 0 && line != buf) memmove(buf, line, rem);
                    len = rem;
                    buf[len] = '\0';
                }
            }
            if (pfd.revents & (POLLHUP | POLLERR)) break;
        }
    }

    unlink(pin_path);
    printf("{\"status\":\"stopped\"}\n");
    fflush(stdout);

    close(prog_fd);
    close(fd_buckets);
    close(fd_cfg);
    return 0;
}
