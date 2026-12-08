/*
 * guard.bpf.c — Kernel-native per-app background blocker & foreground bandwidth limiter
 *
 * Uses BPF_PROG_TYPE_CGROUP_SKB (ingress & egress) attached via BPF_LINK_CREATE
 * to /sys/fs/cgroup (Android 15 GKI 6.6).
 *
 * Safety:
 *   - BPF_LINK_CREATE guarantees automatic kernel detach when the userspace daemon exits.
 *   - Apps not present in map_rules pass immediately in O(1).
 *   - Tiny control packets (<= 100 bytes) are never rate-limited in foreground so TCP ACKs stay healthy.
 */

#include "guard_common.h"

#define SEC(name) __attribute__((section(name), used))
#ifndef __always_inline
#define __always_inline inline __attribute__((always_inline))
#endif

/* Minimal mirror of kernel struct __sk_buff (only fields we read) */
struct __sk_buff {
    u32 len;
    u32 pkt_type;
    u32 mark;
    u32 queue_mapping;
    u32 protocol;
    u32 vlan_present;
    u32 vlan_tci;
    u32 vlan_proto;
    u32 priority;
    u32 ingress_ifindex;
    u32 ifindex;
    u32 tc_index;
    u32 cb[5];
    u32 hash;
    u32 tc_classid;
    u32 data;
    u32 data_end;
    u32 napi_id;
    u32 family;
    u32 remote_ip4;
    u32 local_ip4;
    u32 remote_ip6[4];
    u32 local_ip6[4];
    u32 remote_port;
    u32 local_port;
};

/* Linux BPF helpers (stable UAPI IDs) */
static void *(*bpf_map_lookup_elem)(void *map, const void *key) = (void *)1;
static long  (*bpf_map_update_elem)(void *map, const void *key, const void *value, u64 flags) = (void *)2;
static u64   (*bpf_ktime_get_ns)(void) = (void *)5;
static u32   (*bpf_get_socket_uid)(struct __sk_buff *skb) = (void *)47;

struct bpf_map_placeholder {
    u32 type;
    u32 key_size;
    u32 value_size;
    u32 max_entries;
};

SEC(".maps")
struct bpf_map_placeholder map_state = {
    .type = 2, /* BPF_MAP_TYPE_ARRAY */
    .key_size = 4,
    .value_size = 4,
    .max_entries = STATE_MAX_ENTRIES,
};

SEC(".maps")
struct bpf_map_placeholder map_rules = {
    .type = 1, /* BPF_MAP_TYPE_HASH */
    .key_size = 4,
    .value_size = sizeof(struct guard_rule),
    .max_entries = GUARD_MAX_RULES,
};

SEC(".maps")
struct bpf_map_placeholder map_buckets = {
    .type = 1, /* BPF_MAP_TYPE_HASH */
    .key_size = 4,
    .value_size = sizeof(struct guard_bucket),
    .max_entries = GUARD_MAX_RULES,
};

SEC(".maps")
struct bpf_map_placeholder map_stats = {
    .type = 1, /* BPF_MAP_TYPE_HASH */
    .key_size = 4,
    .value_size = sizeof(struct guard_stats),
    .max_entries = GUARD_MAX_RULES,
};

static __always_inline u32 state_get(u32 idx, u32 defval) {
    u32 key = idx;
    u32 *val = bpf_map_lookup_elem(&map_state, &key);
    return val ? *val : defval;
}

static __always_inline void record_stat(u32 uid, u32 len, int kind) {
    struct guard_stats *st = bpf_map_lookup_elem(&map_stats, &uid);
    if (!st) {
        struct guard_stats zero = {};
        if (kind == 0) { zero.passed_bytes = len; zero.passed_pkts = 1; }
        else if (kind == 1) { zero.dropped_bg_bytes = len; zero.dropped_bg_pkts = 1; }
        else { zero.throttled_bytes = len; zero.throttled_pkts = 1; }
        bpf_map_update_elem(&map_stats, &uid, &zero, 0);
        return;
    }
    if (kind == 0) {
        __sync_fetch_and_add(&st->passed_bytes, len);
        __sync_fetch_and_add(&st->passed_pkts, 1);
    } else if (kind == 1) {
        __sync_fetch_and_add(&st->dropped_bg_bytes, len);
        __sync_fetch_and_add(&st->dropped_bg_pkts, 1);
    } else {
        __sync_fetch_and_add(&st->throttled_bytes, len);
        __sync_fetch_and_add(&st->throttled_pkts, 1);
    }
}

static __always_inline int check_token_bucket(u32 uid, u32 len, const struct guard_rule *rule) {
    u64 rate = (u64)rule->fg_rate_bps;
    if (rate == 0)
        return 1;

    u64 burst = (u64)rule->burst_bytes;
    if (burst < 131072ULL) {
        burst = rate;
        if (burst < 131072ULL)
            burst = 131072ULL; /* Always >= 2x max GRO packet (64 KB) to prevent stall */
    }

    u64 now = bpf_ktime_get_ns();
    struct guard_bucket *b = bpf_map_lookup_elem(&map_buckets, &uid);
    if (!b) {
        struct guard_bucket init = {
            .last_ns = now,
            .tokens = (burst > len) ? (burst - len) : 0,
        };
        bpf_map_update_elem(&map_buckets, &uid, &init, 0);
        return 1;
    }

    u64 last = b->last_ns;
    u64 elapsed = (now > last) ? (now - last) : 0;
    if (elapsed > 1000000000ULL)
        elapsed = 1000000000ULL;

    /* Refill scaled safely in 64-bit arithmetic without overflow */
    u64 refill = (elapsed * rate) / 1000000000ULL;
    u64 tokens = b->tokens + refill;
    if (tokens > burst)
        tokens = burst;

    if (tokens >= (u64)len) {
        b->tokens = tokens - (u64)len;
        b->last_ns = now;
        return 1; /* ALLOW */
    }

    /* Not enough tokens yet — update timestamp/tokens and DROP packet to pace TCP/QUIC */
    b->tokens = tokens;
    b->last_ns = now;
    return 0; /* THROTTLE DROP */
}

static __always_inline int eval_packet(struct __sk_buff *skb, int is_ingress) {
    if (!state_get(STATE_ENABLED, 1))
        return 1;

    u32 uid = bpf_get_socket_uid(skb);
    /* Never interfere with root/system/self */
    if (uid == 0 || uid == 1000 || uid == state_get(STATE_SELF_UID, 0))
        return 1;

    struct guard_rule *rule = bpf_map_lookup_elem(&map_rules, &uid);
    if (!rule || rule->flags == 0)
        return 1;

    u32 len = skb->len;

    /* 1. Always-block rule */
    if (rule->flags & RULE_BLOCK_ALWAYS) {
        record_stat(uid, len, 1);
        return 0;
    }

    u32 fg_uid = state_get(STATE_FG_UID, 0);
    int in_fg = (fg_uid != 0 && uid == fg_uid);

    /* 2. Background internet blocker */
    if (!in_fg && (rule->flags & RULE_BLOCK_BG)) {
        record_stat(uid, len, 1);
        return 0;
    }

    /* 3. Foreground download rate limiter (ingress payload packets > 100B) */
    if (in_fg && is_ingress && (rule->flags & RULE_LIMIT_FG) && rule->fg_rate_bps > 0) {
        if (len > 100) {
            if (!check_token_bucket(uid, len, rule)) {
                record_stat(uid, len, 2);
                return 0;
            }
        }
    }

    record_stat(uid, len, 0);
    return 1;
}

SEC("cgroup_skb/ingress")
int guard_ingress(struct __sk_buff *skb) {
    return eval_packet(skb, 1);
}

SEC("cgroup_skb/egress")
int guard_egress(struct __sk_buff *skb) {
    return eval_packet(skb, 0);
}

SEC("license")
char LICENSE[] = "GPL";
