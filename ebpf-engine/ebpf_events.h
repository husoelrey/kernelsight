#ifndef RMX_EBPF_EVENTS_H
#define RMX_EBPF_EVENTS_H

#ifdef __BPF__
typedef unsigned char      u8;
typedef unsigned short     u16;
typedef unsigned int       u32;
typedef unsigned long long u64;
typedef signed int         s32;
typedef signed long long   s64;
#else
#include <stdint.h>
typedef uint8_t  u8;
typedef uint16_t u16;
typedef uint32_t u32;
typedef uint64_t u64;
typedef int32_t  s32;
typedef int64_t  s64;
#endif

#define EVT_OPENAT  1
#define EVT_EXEC    2
#define EVT_NET_TCP 3
#define EVT_NET_UDP 4
#define EVT_DNS     5

#define MASK_OPENAT (1U << 0)
#define MASK_EXEC   (1U << 1)
#define MASK_NET    (1U << 2)
#define MASK_UDP    (1U << 3) /* UDP + DNS */
#define MASK_ALL    (MASK_OPENAT | MASK_EXEC | MASK_NET | MASK_UDP)

#define CFG_SELF_PID    0
#define CFG_ENABLE_MASK 1
#define CFG_FILTER_UID  2
#define CFG_NO_NOISY    3
#define CFG_MAX_ENTRIES 4

#define FILTER_UID_ALL  0xFFFFFFFFU

/* Last known UDP peer. Key: socket address (kprobe path) or ((u64)pid << 32) | fd (syscall path) */
struct udp_peer_val {
    u16 family;
    u16 dport;
    u8  daddr[16];
    u32 pend_bytes;  /* payload bytes not reported yet (see UDP_AGG_NS) */
    u64 last_ns;     /* last time this socket was reported, 0 = never */
};

/* Connected UDP sockets (QUIC etc.) are reported at most once per interval with summed bytes. */
#define UDP_AGG_NS 1000000000ULL

/* The same app opening or starting the same path again is reported at most once per interval */
#define PATH_REPEAT_NS 10000000000ULL

/* 192-byte aligned ringbuf event shared between kernel eBPF and userspace */
struct rmx_event {
    u64 ts_ns;
    u32 type;
    u32 pid;
    u32 uid;
    u32 extra;       /* openat flags, payload len for UDP/DNS, or IP proto */
    u16 family;      /* AF_INET=2, AF_INET6=10 */
    u16 sport;       /* host byte order */
    u16 dport;       /* host byte order */
    u8  oldstate;
    u8  newstate;
    u8  saddr[16];
    u8  daddr[16];
    char comm[16];
    char path[112];  /* filename for openat/exec, or raw DNS QNAME wire bytes for EVT_DNS */
};

#endif /* RMX_EBPF_EVENTS_H */
