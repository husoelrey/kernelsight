/*
 * monitor.bpf.c — Read-only eBPF system, TCP, UDP & DNS monitor for RMX3771 (GKI 6.6 ARM64)
 *
 * Compiled with NDK clang:
 *   clang --target=bpfel -O2 -g -Wall -c monitor.bpf.c -o monitor.bpf.o
 *
 * Strictly read-only observation (passes Linux 6.6 eBPF verifier):
 *   1. tp/raw_syscalls/sys_enter  -> openat(56), execve(221)/execveat(281),
 *                                    connect(203) [peer cache], sendto(206)/sendmsg(211)/
 *                                    sendmmsg(269) [UDP & DNS QNAME]
 *                                    only the fallback for (3), (4) and (5)
 *   2. tp/sock/inet_sock_set_state -> IPv4 & IPv6 TCP connections with App UID
 *   3. kprobe/udp_sendmsg, kprobe/udpv6_sendmsg -> UDP & DNS (GKI 6.6)
 *   4. kprobe/do_filp_open -> file opens
 *   5. tp/sched/sched_process_exec -> started programs
 *
 * Why (3)-(5): raw_syscalls only fires for tasks carrying TIF_SYSCALL_TRACEPOINT, and recent KernelSU
 * versions clear that flag for ordinary apps and netd. Their syscalls are invisible to (1).
 */

#include "ebpf_events.h"

#define SEC(name) __attribute__((section(name), used))
#ifndef __always_inline
#define __always_inline inline __attribute__((always_inline))
#endif

/* ARM64 Linux syscall numbers (include/uapi/asm-generic/unistd.h) */
#define __NR_openat   56
#define __NR_close    57
#define __NR_write    64
#define __NR_connect  203
#define __NR_sendto   206
#define __NR_sendmsg  211
#define __NR_execve   221
#define __NR_sendmmsg 269
#define __NR_execveat 281

/* TCP states */
#define TCP_ESTABLISHED 1
#define TCP_SYN_SENT    2
#define TCP_CLOSE       7

#define AF_INET  2
#define AF_INET6 10

/* Linux BPF helper function pointers (stable UAPI IDs) */
static void *(*bpf_map_lookup_elem)(void *map, const void *key) = (void *)1;
static long  (*bpf_map_update_elem)(void *map, const void *key, const void *value, u64 flags) = (void *)2;
static long  (*bpf_map_delete_elem)(void *map, const void *key) = (void *)3;
static u64   (*bpf_ktime_get_ns)(void) = (void *)5;
static u64   (*bpf_get_current_pid_tgid)(void) = (void *)14;
static u64   (*bpf_get_current_uid_gid)(void) = (void *)15;
static long  (*bpf_get_current_comm)(void *buf, u32 size_of_buf) = (void *)16;
static long  (*bpf_probe_read_user)(void *dst, u32 size, const void *unsafe_ptr) = (void *)112;
static long  (*bpf_probe_read_kernel)(void *dst, u32 size, const void *unsafe_ptr) = (void *)113;
static long  (*bpf_probe_read_user_str)(void *dst, u32 size, const void *unsafe_ptr) = (void *)114;
static long  (*bpf_probe_read_kernel_str)(void *dst, u32 size, const void *unsafe_ptr) = (void *)115;
static void *(*bpf_ringbuf_reserve)(void *ringbuf, u64 size, u64 flags) = (void *)131;
static void  (*bpf_ringbuf_submit)(void *data, u64 flags) = (void *)132;
static void  (*bpf_ringbuf_discard)(void *data, u64 flags) = (void *)133;

struct bpf_map_placeholder {
    u32 type;
    u32 key_size;
    u32 value_size;
    u32 max_entries;
};

SEC(".maps")
struct bpf_map_placeholder map_events = {
    .type = 27,            /* BPF_MAP_TYPE_RINGBUF */
    .key_size = 0,
    .value_size = 0,
    .max_entries = 256 * 1024,
};

SEC(".maps")
struct bpf_map_placeholder map_cfg = {
    .type = 2,             /* BPF_MAP_TYPE_ARRAY */
    .key_size = 4,
    .value_size = 4,
    .max_entries = CFG_MAX_ENTRIES,
};

SEC(".maps")
struct bpf_map_placeholder map_udp_peers = {
    .type = 9,             /* BPF_MAP_TYPE_LRU_HASH */
    .key_size = 8,
    .value_size = sizeof(struct udp_peer_val),
    .max_entries = 2048,
};

SEC(".maps")
struct bpf_map_placeholder map_seen = {
    .type = 9,             /* BPF_MAP_TYPE_LRU_HASH: hash of (type, uid, path) -> last report time */
    .key_size = 8,
    .value_size = 8,
    .max_entries = 4096,
};

struct tp_sys_enter_ctx {
    u64 common;
    s64 id;
    u64 args[6];
};

struct tp_inet_sock_set_state_ctx {
    u64 common;
    const void *skaddr;
    s32 oldstate;
    s32 newstate;
    u16 sport;
    u16 dport;
    u16 family;
    u16 protocol;
    u32 saddr4;
    u32 daddr4;
    u32 saddr6[4];
    u32 daddr6[4];
};

/* Minimal sockaddr layouts matching Linux UAPI */
struct sa_in {
    u16 sin_family;
    u16 sin_port;
    u8  sin_addr[4];
};

struct sa_in6 {
    u16 sin6_family;
    u16 sin6_port;
    u32 sin6_flowinfo;
    u8  sin6_addr[16];
};

struct user_msghdr_min {
    u64 msg_name;
    u32 msg_namelen;
    u32 _pad0;
    u64 msg_iov;
    u64 msg_iovlen;
};

struct iovec_min {
    u64 iov_base;
    u64 iov_len;
};

static __always_inline u16 bswap16(u16 x) {
    return (u16)((x >> 8) | (x << 8));
}

static __always_inline u32 cfg_get(u32 idx, u32 defval) {
    u32 key = idx;
    u32 *val = bpf_map_lookup_elem(&map_cfg, &key);
    return val ? *val : defval;
}

static __always_inline int is_noisy_path(const char *p) {
    if (p[0] != '/')
        return 0;
    if (p[1] == 'p' && p[2] == 'r' && p[3] == 'o' && p[4] == 'c' && p[5] == '/')
        return 1;
    if (p[1] == 's' && p[2] == 'y' && p[3] == 's' && p[4] == '/')
        return 1;
    if (p[1] == 'd' && p[2] == 'e' && p[3] == 'v' && p[4] == '/')
        return 1;
    return 0;
}

static __always_inline int parse_sockaddr(const void *uaddr, struct udp_peer_val *out) {
    u16 fam = 0;
    if (bpf_probe_read_user(&fam, sizeof(fam), uaddr) != 0)
        return -1;
    if (fam == AF_INET) {
        struct sa_in sa = {};
        if (bpf_probe_read_user(&sa, sizeof(sa), uaddr) != 0)
            return -1;
        out->family = AF_INET;
        out->dport = bswap16(sa.sin_port);
        __builtin_memset(out->daddr, 0, sizeof(out->daddr));
        __builtin_memcpy(out->daddr, sa.sin_addr, 4);
        return 0;
    } else if (fam == AF_INET6) {
        struct sa_in6 sa6 = {};
        if (bpf_probe_read_user(&sa6, sizeof(sa6), uaddr) != 0)
            return -1;
        out->family = AF_INET6;
        out->dport = bswap16(sa6.sin6_port);
        __builtin_memcpy(out->daddr, sa6.sin6_addr, 16);
        return 0;
    }
    return -1;
}

SEC("tp/raw_syscalls/sys_enter")
int handle_sys_enter(struct tp_sys_enter_ctx *ctx) {
    s64 nr = ctx->id;
    u32 mask = cfg_get(CFG_ENABLE_MASK, MASK_ALL);

    /* Fast path: ignore unrelated syscalls immediately */
    if (nr != __NR_openat && nr != __NR_execve && nr != __NR_execveat &&
        nr != __NR_connect && nr != __NR_sendto && nr != __NR_sendmsg &&
        nr != __NR_sendmmsg && nr != __NR_write && nr != __NR_close) {
        return 0;
    }

    u32 pid = (u32)(bpf_get_current_pid_tgid() >> 32);

    /* Cleanup tracked UDP/DNS socket peer on close() */
    if (nr == __NR_close) {
        if (!(mask & MASK_UDP))
            return 0;
        u32 fd = (u32)(*(volatile u64 *)&ctx->args[0]);
        u64 key = ((u64)pid << 32) | (u64)fd;
        bpf_map_delete_elem(&map_udp_peers, &key);
        return 0;
    }

    /* Track connected socket peer (e.g. Android netd/resolv connect(fd, 8.8.8.8:53)) */
    if (nr == __NR_connect) {
        if (!(mask & MASK_UDP))
            return 0;
        u32 fd = (u32)(*(volatile u64 *)&ctx->args[0]);
        u64 uaddr = *(volatile u64 *)&ctx->args[1];
        if (!uaddr)
            return 0;
        struct udp_peer_val peer = {};
        if (parse_sockaddr((const void *)uaddr, &peer) == 0 && peer.dport != 0) {
            u64 key = ((u64)pid << 32) | (u64)fd;
            bpf_map_update_elem(&map_udp_peers, &key, &peer, 0);
        }
        return 0;
    }

    u32 self_pid = cfg_get(CFG_SELF_PID, 0);
    if (self_pid && pid == self_pid)
        return 0;

    u32 uid = (u32)bpf_get_current_uid_gid();
    u32 filter_uid = cfg_get(CFG_FILTER_UID, FILTER_UID_ALL);
    if (filter_uid != FILTER_UID_ALL && uid != filter_uid)
        return 0;

    /* Handle sendto() / sendmsg() / sendmmsg() / write() on DNS or UDP sockets */
    if (nr == __NR_sendto || nr == __NR_sendmsg || nr == __NR_sendmmsg || nr == __NR_write) {
        if (!(mask & MASK_UDP))
            return 0;

        u32 fd = (u32)(*(volatile u64 *)&ctx->args[0]);
        u64 ubuf = 0;
        u64 ulen = 0;
        u64 uaddr = 0;

        if (nr == __NR_sendto) {
            ubuf  = *(volatile u64 *)&ctx->args[1];
            ulen  = *(volatile u64 *)&ctx->args[2];
            uaddr = *(volatile u64 *)&ctx->args[4];
        } else if (nr == __NR_write) {
            ubuf = *(volatile u64 *)&ctx->args[1];
            ulen = *(volatile u64 *)&ctx->args[2];
            if (ulen < 4 || ulen > 1500)
                return 0;
        } else {
            /* sendmsg(fd, msghdr *) or sendmmsg(fd, mmsghdr *, vlen): mmsghdr starts with a msghdr,
             * so a batch is described by its first message and its byte count is a lower bound. */
            u64 umsg = *(volatile u64 *)&ctx->args[1];
            if (!umsg)
                return 0;
            struct user_msghdr_min m = {};
            if (bpf_probe_read_user(&m, sizeof(m), (const void *)umsg) != 0)
                return 0;
            uaddr = m.msg_name;
            if (m.msg_iov && m.msg_iovlen > 0) {
                struct iovec_min iov = {};
                if (bpf_probe_read_user(&iov, sizeof(iov), (const void *)m.msg_iov) == 0) {
                    ubuf = iov.iov_base;
                    ulen = iov.iov_len;
                }
            }
        }

        struct udp_peer_val peer = {};
        struct udp_peer_val *cached = 0;
        int has_peer = 0;

        if (uaddr) {
            if (parse_sockaddr((const void *)uaddr, &peer) == 0 && peer.dport != 0) {
                has_peer = 1;
            }
        } else {
            u64 key = ((u64)pid << 32) | (u64)fd;
            cached = bpf_map_lookup_elem(&map_udp_peers, &key);
            if (cached) {
                peer = *cached;
                has_peer = 1;
            }
        }

        if (!has_peer)
            return 0;

        /* For connected sockets without dest_addr, capture DNS(53), NTP(123), QUIC/STUN or non-HTTP UDP */
        if (!uaddr) {
            if (nr == __NR_write && peer.dport != 53 && peer.dport != 123 && peer.dport != 19999)
                return 0;
            if (nr != __NR_write && peer.dport != 53 && peer.dport != 123 && peer.dport != 443)
                return 0;

            /* One QUIC stream sends hundreds of packets per second: sum them up instead of
             * flooding the ring buffer. DNS queries are always reported one by one. */
            if (cached && peer.dport != 53) {
                u64 now = bpf_ktime_get_ns();
                u32 total = cached->pend_bytes + (u32)ulen;
                if (cached->last_ns && now - cached->last_ns < UDP_AGG_NS) {
                    cached->pend_bytes = total;
                    return 0;
                }
                cached->pend_bytes = 0;
                cached->last_ns = now;
                ulen = total;
            }
        }

        u32 evt_type = (peer.dport == 53 && ulen >= 17 && ubuf) ? EVT_DNS : EVT_NET_UDP;

        struct rmx_event *e = bpf_ringbuf_reserve(&map_events, sizeof(*e), 0);
        if (!e)
            return 0;

        e->ts_ns = bpf_ktime_get_ns();
        e->type = evt_type;
        e->pid = pid;
        e->uid = uid;
        e->extra = (u32)ulen;
        e->family = peer.family;
        e->sport = 0;
        e->dport = peer.dport;
        e->oldstate = 0;
        e->newstate = 0;
        __builtin_memset(e->saddr, 0, sizeof(e->saddr));
        __builtin_memcpy(e->daddr, peer.daddr, sizeof(e->daddr));
        __builtin_memset(e->path, 0, sizeof(e->path));
        bpf_get_current_comm(e->comm, sizeof(e->comm));

        if (evt_type == EVT_DNS) {
            bpf_probe_read_user(e->path, 96, (const void *)(ubuf + 12));
        }

        bpf_ringbuf_submit(e, 0);
        return 0;
    }

    /* Handle openat / execve / execveat */
    u32 evt_type = 0;
    u64 path_addr = 0;
    u32 extra_flags = 0;

    if (nr == __NR_openat) {
        if (!(mask & MASK_OPENAT))
            return 0;
        evt_type = EVT_OPENAT;
        path_addr = *(volatile u64 *)&ctx->args[1];
        extra_flags = (u32)(*(volatile u64 *)&ctx->args[2]);
    } else if (nr == __NR_execve) {
        if (!(mask & MASK_EXEC))
            return 0;
        evt_type = EVT_EXEC;
        path_addr = *(volatile u64 *)&ctx->args[0];
    } else if (nr == __NR_execveat) {
        if (!(mask & MASK_EXEC))
            return 0;
        evt_type = EVT_EXEC;
        path_addr = *(volatile u64 *)&ctx->args[1];
    } else {
        return 0;
    }

    struct rmx_event *e = bpf_ringbuf_reserve(&map_events, sizeof(*e), 0);
    if (!e)
        return 0;

    e->ts_ns = bpf_ktime_get_ns();
    e->type = evt_type;
    e->pid = pid;
    e->uid = uid;
    e->extra = extra_flags;
    e->family = 0;
    e->sport = 0;
    e->dport = 0;
    e->oldstate = 0;
    e->newstate = 0;
    e->path[0] = '\0';

    bpf_get_current_comm(e->comm, sizeof(e->comm));
    if (path_addr) {
        long n = bpf_probe_read_user_str(e->path, sizeof(e->path), (const void *)path_addr);
        if (n <= 1) {
            bpf_ringbuf_discard(e, 0);
            return 0;
        }
    }

    if (evt_type == EVT_OPENAT && cfg_get(CFG_NO_NOISY, 0)) {
        if (is_noisy_path(e->path)) {
            bpf_ringbuf_discard(e, 0);
            return 0;
        }
    }

    bpf_ringbuf_submit(e, 0);
    return 0;
}

SEC("tp/sock/inet_sock_set_state")
int handle_inet_sock_set_state(struct tp_inet_sock_set_state_ctx *ctx) {
    if (!(cfg_get(CFG_ENABLE_MASK, MASK_ALL) & MASK_NET))
        return 0;

    s32 newstate = ctx->newstate;
    if (newstate != TCP_SYN_SENT && newstate != TCP_ESTABLISHED && newstate != TCP_CLOSE)
        return 0;

    u16 family = ctx->family;
    if (family != AF_INET && family != AF_INET6)
        return 0;

    u32 pid = (u32)(bpf_get_current_pid_tgid() >> 32);
    u32 uid = (u32)bpf_get_current_uid_gid();
    u32 filter_uid = cfg_get(CFG_FILTER_UID, FILTER_UID_ALL);
    if (filter_uid != FILTER_UID_ALL && uid != filter_uid)
        return 0;

    u32 s4 = 0, d4 = 0;
    u32 s6_0 = 0, s6_1 = 0, s6_2 = 0, s6_3 = 0;
    u32 d6_0 = 0, d6_1 = 0, d6_2 = 0, d6_3 = 0;
    if (family == AF_INET) {
        s4 = *(volatile u32 *)&ctx->saddr4;
        d4 = *(volatile u32 *)&ctx->daddr4;
    } else {
        s6_0 = *(volatile u32 *)&ctx->saddr6[0];
        s6_1 = *(volatile u32 *)&ctx->saddr6[1];
        s6_2 = *(volatile u32 *)&ctx->saddr6[2];
        s6_3 = *(volatile u32 *)&ctx->saddr6[3];
        d6_0 = *(volatile u32 *)&ctx->daddr6[0];
        d6_1 = *(volatile u32 *)&ctx->daddr6[1];
        d6_2 = *(volatile u32 *)&ctx->daddr6[2];
        d6_3 = *(volatile u32 *)&ctx->daddr6[3];
    }

    struct rmx_event *e = bpf_ringbuf_reserve(&map_events, sizeof(*e), 0);
    if (!e)
        return 0;

    e->ts_ns = bpf_ktime_get_ns();
    e->type = EVT_NET_TCP;
    e->pid = pid;
    e->uid = uid;
    e->extra = ctx->protocol;
    e->family = family;
    e->sport = ctx->sport;
    e->dport = ctx->dport;
    e->oldstate = (u8)ctx->oldstate;
    e->newstate = (u8)newstate;
    e->path[0] = '\0';

    bpf_get_current_comm(e->comm, sizeof(e->comm));

    if (family == AF_INET) {
        *(u32 *)&e->saddr[0] = s4;
        *(u32 *)&e->daddr[0] = d4;
    } else {
        *(u32 *)&e->saddr[0]  = s6_0;
        *(u32 *)&e->saddr[4]  = s6_1;
        *(u32 *)&e->saddr[8]  = s6_2;
        *(u32 *)&e->saddr[12] = s6_3;
        *(u32 *)&e->daddr[0]  = d6_0;
        *(u32 *)&e->daddr[4]  = d6_1;
        *(u32 *)&e->daddr[8]  = d6_2;
        *(u32 *)&e->daddr[12] = d6_3;
    }

    bpf_ringbuf_submit(e, 0);
    return 0;
}

/* Struct offsets on the frozen android15-6.6 GKI ABI (checked against /sys/kernel/btf/vmlinux) */
#define SK_DADDR        0
#define SK_DPORT        12
#define SK_V6_DADDR     56
#define SK_UID          576
#define MSG_NAME        0
#define MSG_ITER_TYPE   16
#define MSG_IOV_OFFSET  24
#define MSG_ITER_PTR    32
#define ITER_IOVEC      0
#define ITER_UBUF       5

struct pt_regs_min {
    u64 regs[31];
    u64 sp;
    u64 pc;
    u64 pstate;
};

static __always_inline int same_peer(const struct udp_peer_val *a, const struct udp_peer_val *b) {
    const u32 *x = (const u32 *)a->daddr, *y = (const u32 *)b->daddr;
    return a->family == b->family && a->dport == b->dport &&
           x[0] == y[0] && x[1] == y[1] && x[2] == y[2] && x[3] == y[3];
}

static __always_inline int trace_udp_send(struct pt_regs_min *ctx, int v6) {
    u64 sk = ctx->regs[0];
    u64 msg = ctx->regs[1];
    u32 len = (u32)ctx->regs[2];

    /* Socket owner, not current: netd hands its DNS sockets over to the app that asked */
    u32 uid = 0;
    if (bpf_probe_read_kernel(&uid, sizeof(uid), (const void *)(sk + SK_UID)) != 0)
        return 0;
    u32 filter_uid = cfg_get(CFG_FILTER_UID, FILTER_UID_ALL);
    if (filter_uid != FILTER_UID_ALL && uid != filter_uid)
        return 0;

    struct udp_peer_val peer = {};
    u16 port = 0;
    u64 name = 0;
    bpf_probe_read_kernel(&name, sizeof(name), (const void *)(msg + MSG_NAME));
    if (name) {
        u16 fam = 0;
        bpf_probe_read_kernel(&fam, sizeof(fam), (const void *)name);
        if (fam != (v6 ? AF_INET6 : AF_INET))
            return 0; /* IPv4 on an IPv6 socket continues into udp_sendmsg and is counted there */
        bpf_probe_read_kernel(&port, sizeof(port), (const void *)(name + 2));
        if (v6)
            bpf_probe_read_kernel(peer.daddr, 16, (const void *)(name + 8));
        else
            bpf_probe_read_kernel(peer.daddr, 4, (const void *)(name + 4));
    } else {
        bpf_probe_read_kernel(&port, sizeof(port), (const void *)(sk + SK_DPORT));
        if (v6)
            bpf_probe_read_kernel(peer.daddr, 16, (const void *)(sk + SK_V6_DADDR));
        else
            bpf_probe_read_kernel(peer.daddr, 4, (const void *)(sk + SK_DADDR));
    }
    peer.family = v6 ? AF_INET6 : AF_INET;
    peer.dport = bswap16(port);
    if (peer.dport == 0)
        return 0;
    if (v6) {
        const u32 *w = (const u32 *)peer.daddr;
        if (w[0] == 0 && w[1] == 0 && w[2] == 0xffff0000U)
            return 0; /* IPv4-mapped: also continues into udp_sendmsg */
        if (peer.dport != 53 && w[0] == 0 && w[1] == 0 && w[2] == 0 && w[3] == 0x01000000U)
            return 0; /* ::1 never leaves the device */
    } else if (peer.dport != 53 && peer.daddr[0] == 127) {
        return 0; /* loopback; DNS is kept because local ad blockers listen there */
    }

    /* Same summing rule as the syscall path; DNS queries are always reported one by one */
    u64 now = bpf_ktime_get_ns();
    if (peer.dport != 53) {
        u64 key = sk;
        struct udp_peer_val *old = bpf_map_lookup_elem(&map_udp_peers, &key);
        if (old && same_peer(old, &peer)) {
            u32 total = old->pend_bytes + len;
            if (now - old->last_ns < UDP_AGG_NS) {
                old->pend_bytes = total;
                return 0;
            }
            old->pend_bytes = 0;
            old->last_ns = now;
            len = total;
        } else {
            peer.last_ns = now;
            bpf_map_update_elem(&map_udp_peers, &key, &peer, 0);
        }
    }

    u64 ubuf = 0;
    if (peer.dport == 53 && len >= 17) {
        u8 iter_type = 0xff;
        u64 off = 0;
        bpf_probe_read_kernel(&iter_type, sizeof(iter_type), (const void *)(msg + MSG_ITER_TYPE));
        bpf_probe_read_kernel(&off, sizeof(off), (const void *)(msg + MSG_IOV_OFFSET));
        bpf_probe_read_kernel(&ubuf, sizeof(ubuf), (const void *)(msg + MSG_ITER_PTR));
        if (iter_type == ITER_IOVEC) {
            u64 iov = ubuf;
            ubuf = 0;
            bpf_probe_read_kernel(&ubuf, sizeof(ubuf), (const void *)iov);
        } else if (iter_type != ITER_UBUF) {
            ubuf = 0;
        }
        if (ubuf)
            ubuf += off;
    }

    struct rmx_event *e = bpf_ringbuf_reserve(&map_events, sizeof(*e), 0);
    if (!e)
        return 0;
    __builtin_memset(e, 0, sizeof(*e));
    e->ts_ns = now;
    e->type = ubuf ? EVT_DNS : EVT_NET_UDP;
    e->pid = (u32)(bpf_get_current_pid_tgid() >> 32);
    e->uid = uid;
    e->extra = len;
    e->family = peer.family;
    e->dport = peer.dport;
    __builtin_memcpy(e->daddr, peer.daddr, sizeof(e->daddr));
    bpf_get_current_comm(e->comm, sizeof(e->comm));
    if (ubuf)
        bpf_probe_read_user(e->path, 96, (const void *)(ubuf + 12));
    bpf_ringbuf_submit(e, 0);
    return 0;
}

SEC("kprobe/udp_sendmsg")
int handle_udp_sendmsg(struct pt_regs_min *ctx) {
    return trace_udp_send(ctx, 0);
}

SEC("kprobe/udpv6_sendmsg")
int handle_udpv6_sendmsg(struct pt_regs_min *ctx) {
    return trace_udp_send(ctx, 1);
}

/* Starts a file/exec event if the current process passes the filters, else returns 0 */
static __always_inline struct rmx_event *path_event(u32 type) {
    u32 pid = (u32)(bpf_get_current_pid_tgid() >> 32);
    u32 self_pid = cfg_get(CFG_SELF_PID, 0);
    if (self_pid && pid == self_pid)
        return 0;
    u32 uid = (u32)bpf_get_current_uid_gid();
    u32 filter_uid = cfg_get(CFG_FILTER_UID, FILTER_UID_ALL);
    if (filter_uid != FILTER_UID_ALL && uid != filter_uid)
        return 0;

    struct rmx_event *e = bpf_ringbuf_reserve(&map_events, sizeof(*e), 0);
    if (!e)
        return 0;
    __builtin_memset(e, 0, sizeof(*e));
    e->ts_ns = bpf_ktime_get_ns();
    e->type = type;
    e->pid = pid;
    e->uid = uid;
    bpf_get_current_comm(e->comm, sizeof(e->comm));
    return e;
}

/* e->path is zero padded, so equal paths always give equal words */
static __always_inline int seen_recently(const struct rmx_event *e) {
    const u64 *w = (const u64 *)e->path;
    u64 h = 0xcbf29ce484222325ULL ^ (((u64)e->type << 32) | e->uid);
#pragma clang loop unroll(full)
    for (int i = 0; i < (int)(sizeof(e->path) / 8); i++) {
        h = (h ^ w[i]) * 0x100000001b3ULL;
        h ^= h >> 29;
    }
    u64 now = e->ts_ns;
    u64 *last = bpf_map_lookup_elem(&map_seen, &h);
    if (last && now - *last < PATH_REPEAT_NS)
        return 1;
    bpf_map_update_elem(&map_seen, &h, &now, 0);
    return 0;
}

#define FMODE_EXEC 0x20 /* open done by execve itself, reported by sched_process_exec */

/* struct file *do_filp_open(int dfd, struct filename *pathname, const struct open_flags *op)
 * The path is already copied into the kernel here, so it cannot be missed by a page fault. */
SEC("kprobe/do_filp_open")
int handle_do_filp_open(struct pt_regs_min *ctx) {
    u64 filename = ctx->regs[1];
    u64 op = ctx->regs[2];
    u32 flags = 0;
    bpf_probe_read_kernel(&flags, sizeof(flags), (const void *)op); /* open_flags.open_flag */
    if (flags & FMODE_EXEC)
        return 0;
    u64 name = 0;
    if (bpf_probe_read_kernel(&name, sizeof(name), (const void *)filename) != 0 || !name)
        return 0; /* filename.name */

    struct rmx_event *e = path_event(EVT_OPENAT);
    if (!e)
        return 0;
    e->extra = flags;
    long n = bpf_probe_read_kernel_str(e->path, sizeof(e->path), (const void *)name);
    if (n <= 1 || (cfg_get(CFG_NO_NOISY, 0) && is_noisy_path(e->path)) || seen_recently(e)) {
        bpf_ringbuf_discard(e, 0);
        return 0;
    }
    bpf_ringbuf_submit(e, 0);
    return 0;
}

struct tp_sched_process_exec_ctx {
    u64 common;
    u32 filename_loc; /* low 16 bits: offset of the string inside this record */
    s32 pid;
    s32 old_pid;
};

SEC("tp/sched/sched_process_exec")
int handle_sched_process_exec(struct tp_sched_process_exec_ctx *ctx) {
    u32 off = ctx->filename_loc & 0xffff;
    struct rmx_event *e = path_event(EVT_EXEC);
    if (!e)
        return 0;
    if (bpf_probe_read_kernel_str(e->path, sizeof(e->path), (const char *)ctx + off) <= 1 ||
        seen_recently(e)) {
        bpf_ringbuf_discard(e, 0);
        return 0;
    }
    bpf_ringbuf_submit(e, 0);
    return 0;
}

SEC("license")
char LICENSE[] = "GPL";
