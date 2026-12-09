/*
 * ratelimit.bpf.c — Exact-byte eBPF token bucket for `iptables -m bpf --object-pinned`
 *
 * Program type: BPF_PROG_TYPE_SOCKET_FILTER (bypasses /sys/fs/cgroup netd lock!).
 * Shared across BOTH IPv4 (iptables) and IPv6 (ip6tables) so dual-stack cannot double the cap.
 * Reads exact skb->len (handles MediaTek 5G/Wi-Fi 5KB-64KB GRO coalesced super-packets).
 *
 * Return semantics for xt_bpf:
 *   return 1 -> MATCH (iptables executes -j DROP)
 *   return 0 -> NO MATCH (packet passes to next rule / app)
 */

#include "xt_limiter_common.h"

#define SEC(name) __attribute__((section(name), used))

struct __sk_buff {
    u32 len;
    u32 pkt_type;
    u32 mark;
};

static void *(*bpf_map_lookup_elem)(void *map, const void *key) = (void *)1;
static u64   (*bpf_ktime_get_ns)(void) = (void *)5;

struct bpf_map_placeholder {
    u32 type;
    u32 key_size;
    u32 value_size;
    u32 max_entries;
};

SEC(".maps")
struct bpf_map_placeholder map_cfg = {
    .type = 2, /* BPF_MAP_TYPE_ARRAY */
    .key_size = 4,
    .value_size = sizeof(struct xt_slot_cfg),
    .max_entries = XT_MAX_SLOTS,
};

SEC(".maps")
struct bpf_map_placeholder map_buckets = {
    .type = 2, /* BPF_MAP_TYPE_ARRAY */
    .key_size = 4,
    .value_size = sizeof(struct xt_slot_bucket),
    .max_entries = XT_MAX_SLOTS,
};

SEC("socket")
int ks_xt_ratelimit(struct __sk_buff *skb) {
    /* Slot index 1..255 passed via upper unused bits 0x7ff00000 of skb->mark */
    u32 slot = (skb->mark >> 20) & 0xFF;
    if (slot == 0)
        return 0; /* No match -> allow */

    struct xt_slot_cfg *cfg = bpf_map_lookup_elem(&map_cfg, &slot);
    if (!cfg || cfg->rate_bps == 0)
        return 0; /* Unlimited */

    u32 len = skb->len;
    /* Let tiny TCP/QUIC control packets (<= 96B) pass cleanly */
    if (len <= 96)
        return 0;

    struct xt_slot_bucket *b = bpf_map_lookup_elem(&map_buckets, &slot);
    if (!b)
        return 0;

    u64 rate = (u64)cfg->rate_bps;
    u64 burst = (u64)cfg->burst_bytes;
    if (burst < 65536ULL)
        burst = 65536ULL; /* >= 64KB max GRO packet so big coalesced skbs never deadlock */

    u64 now = bpf_ktime_get_ns();
    u64 last = b->last_ns;

    if (last == 0) {
        b->last_ns = now;
        b->tokens = (burst > (u64)len) ? (burst - (u64)len) : 0;
        return 0; /* Allow first packet */
    }

    u64 elapsed = (now > last) ? (now - last) : 0;
    if (elapsed > 1000000000ULL)
        elapsed = 1000000000ULL;

    u64 refill = (elapsed * rate) / 1000000000ULL;
    u64 tokens = b->tokens + refill;
    if (tokens > burst)
        tokens = burst;

    if (tokens >= (u64)len) {
        b->tokens = tokens - (u64)len;
        b->last_ns = now;
        return 0; /* ALLOW */
    }

    /* Exceeded exact byte budget -> MATCH so iptables drops this packet */
    b->tokens = tokens;
    b->last_ns = now;
    return 1; /* DROP */
}

SEC("license")
char LICENSE[] = "GPL";
