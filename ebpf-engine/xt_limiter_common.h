#ifndef RMX_XT_LIMITER_COMMON_H
#define RMX_XT_LIMITER_COMMON_H

#ifdef __BPF__
typedef unsigned char      u8;
typedef unsigned short     u16;
typedef unsigned int       u32;
typedef unsigned long long u64;
#else
#include <stdint.h>
typedef uint8_t  u8;
typedef uint16_t u16;
typedef uint32_t u32;
typedef uint64_t u64;
#endif

#define XT_MAX_SLOTS 256
#define XT_PIN_PATH  "/sys/fs/bpf/ks_limiter"

struct xt_slot_cfg {
    u32 rate_bps;    /* Exact bytes/sec limit (0 = unlimited) */
    u32 burst_bytes; /* Tight burst cap in bytes */
};

struct xt_slot_bucket {
    u64 last_ns;
    u64 tokens;
};

#endif /* RMX_XT_LIMITER_COMMON_H */
