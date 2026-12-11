# KernelSight

**VPN-less Android Root eBPF NetGuard (Background Internet Blocker + Foreground Speed Limiter) & App Privacy Inspector** built with Jetpack Compose (Material 3) and zero-dependency Linux GKI 6.6 ARM64 eBPF engines (`BPF_PROG_TYPE_CGROUP_SKB` + `BPF_PROG_TYPE_TRACEPOINT`).

## Highlights (v5.6)
- **Device-wide download limits:** Set independent Wi-Fi and mobile data limits in Guard (1–130 Mbps per connection, or 0 to disable the device limit). Apps on the same connection share its cap while Guard is active.
- **Per-App Background Internet Blocker:** Isolated `iptables`/`ip6tables` (`-m owner` + upper `CONNMARK 0x7ff00000`) chains drop background traffic the moment a protected app leaves the screen — no fake VPN required.
- **Per-App Foreground Speed Limiter with Wi-Fi / Mobile Data Split (`ifb0` + `tc tbf`):** Cap download speed per app (`256 KB/s – 5 MB/s` presets or custom slider `128 KB/s – 8 MB/s`) on **Mobile Data only**, **Wi-Fi + Mobile**, or **Wi-Fi only**, with live `ConnectivityManager` handover detection so Wi-Fi stays 100% unlimited when desired.
- **Zero Stuck Rules:** Uses `BPF_LINK_CREATE` so stopping the service or exiting the daemon automatically detaches both kernel eBPF links in microseconds.
- **App Privacy Inspector:** Pick any app → **Listen & Open App** to see which countries (with flags), companies/orgs (`ipwho.is`), and servers (`rDNS` + DNS QNAME) it connects to, with calm expandable cards and SAF JSON export.
- **Multi-Language:** English (default), Turkish (`TR`), and Spanish (`ES`) with live switching.

## Architecture
- **`ebpf-engine/`**:
  - `guard.bpf.c` + `rmx_ebpf_guard.c` + `build_guard.py` — `BPF_PROG_TYPE_CGROUP_SKB` + `BPF_LINK_CREATE` background blocker & GRO-safe token-bucket rate limiter (`librmx_ebpf_guard.so`).
  - `monitor.bpf.c` + `rmx_ebpf_monitor.c` + `build_ebpf.py` — `BPF_PROG_TYPE_TRACEPOINT` + `BPF_MAP_TYPE_RINGBUF` read-only TCP/UDP/DNS/execve/openat observer (`librmx_ebpf_monitor.so`).
- **`app/`**:
  - Kotlin + Jetpack Compose + Material 3 (`minSdk 33`, `arm64-v8a`), running cleanly over KernelSU / Magisk `su` without modifying `/system`, `/vendor`, or block devices.

## Build
```bash
# Optional: rebuild both eBPF engines from source (requires Android NDK)
python ebpf-engine/build_ebpf.py
python ebpf-engine/build_guard.py

# Build Debug APK (requires JDK 21 + Android SDK)
./gradlew assembleDebug
```
