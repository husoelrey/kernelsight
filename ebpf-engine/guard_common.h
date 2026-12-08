#ifndef RMX_GUARD_COMMON_H
#define RMX_GUARD_COMMON_H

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

#define RULE_BLOCK_BG     (1U << 0) /* Drop ingress + egress when uid != fg_uid */
#define RULE_BLOCK_ALWAYS (1U << 1) /* Drop ingress + egress always */
#define RULE_LIMIT_FG     (1U << 2) /* Apply fg_rate_bps token bucket on ingress when uid == fg_uid */

#define STATE_FG_UID      0
#define STATE_ENABLED     1
#define STATE_SELF_UID    2
#define STATE_MAX_ENTRIES 4

#define GUARD_MAX_RULES   512

struct guard_rule {
    u32 flags;
    u32 fg_rate_bps; /* Bytes per second cap when in foreground (e.g. 1048576 = 1 MB/s) */
    u32 burst_bytes; /* Token bucket burst size (0 = default fg_rate_bps / 2) */
    u32 _pad;
};

struct guard_bucket {
    u64 last_ns;
    u64 tokens;
};

struct guard_stats {
    u64 passed_bytes;
    u64 dropped_bg_bytes;
    u64 throttled_bytes;
    u64 passed_pkts;
    u64 dropped_bg_pkts;
    u64 throttled_pkts;
};

#endif /* RMX_GUARD_COMMON_H */
