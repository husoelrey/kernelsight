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
 *   2. tp/sock/inet_sock_set_state -> IPv4 & IPv6 TCP connections with App UID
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
static long  (*bpf_probe_read_user_str)(void *dst, u32 size, const void *unsafe_ptr) = (void *)114;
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
    .type = 1,             /* BPF_MAP_TYPE_HASH */
    .key_size = 8,
    .value_size = sizeof(struct udp_peer_val),
    .max_entries = 2048,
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

SEC("license")
char LICENSE[] = "GPL";
