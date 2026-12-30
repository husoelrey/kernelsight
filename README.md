<div align="center">

# KernelSight

**VPN-less Android Root eBPF Firewall, Speed Limiter & App Traffic Inspector**

Built with **Kotlin**, **Jetpack Compose (Material 3 Expressive)**, and zero-dependency **Linux GKI 6.6 ARM64 eBPF** engines (`BPF_PROG_TYPE_CGROUP_SKB` + `BPF_PROG_TYPE_TRACEPOINT` + `BPF_PROG_TYPE_KPROBE`).

[![Latest Release](https://img.shields.io/github/v/release/husoelrey/kernelsight?label=Release&color=10B981)](https://github.com/husoelrey/kernelsight/releases/latest)
![Android](https://img.shields.io/badge/Android-13%2B%20(API%2033%2B)-38BDF8)
![ABI](https://img.shields.io/badge/ABI-arm64--v8a-A78BFA)
![Root](https://img.shields.io/badge/Root-KernelSU%20%7C%20Magisk-F59E0B)

[Why KernelSight?](#why-kernelsight) · [Features](#features) · [How It Works](#how-it-works) · [Requirements](#requirements) · [Install](#install) · [Build](#build-from-source) · [Safety](#safety--clean-teardown)

</div>

---

## Why KernelSight?

Most Android firewalls (like NetGuard or AdGuard) occupy Android's **single local VPN slot**. That means you cannot run a real VPN (WireGuard, Proton, Tailscale) at the same time as per-app traffic rules.

**KernelSight** runs directly at the Linux kernel boundary using root (`su`), `iptables`/`ip6tables`, `tc` (`ifb0` + Token Bucket Filter), and native **eBPF** programs:

- **Zero VPN slot usage** — keep your real VPN active while still blocking background traffic or throttling foreground apps.
- **No `/system` or `/vendor` modifications** — works cleanly with **KernelSU / KernelSU-Next** (including temporary/late-load root) and **Magisk**, leaving system partitions untouched.
- **Clean teardown via `BPF_LINK_CREATE`** — stopping the service or exiting the daemon automatically detaches kernel eBPF links in microseconds.

---

## Features

### 1. Guard — VPN-less Firewall, Profiles & Bandwidth Shaper
- **Guard Profiles & Live Switching (v6.0):** Create, rename, duplicate, and switch between full rule+speed profiles (*Default*, *Mobile Saver*, *Gaming*, or custom) with live kernel rule & `tc` updates and optional per-profile Private DNS binding.
- **Private DNS (DoT) Manager & Quick Settings Tiles (v6.0):** Built-in root Private DNS switcher (`Off`, `Auto`, `AdGuard`, `Cloudflare`, `Quad9`, or validated custom hostnames) plus two Android Quick Settings tiles (**KernelSight Guard** and **Private DNS**) for 1-tap switching from the notification shade.
- **Device-Wide Download Limits:** Set independent **Wi-Fi** and **Mobile Data** download caps (`1–130 Mbps` per connection, or `0` to disable). All traffic on the active interface respects the configured ceiling while Guard is running.
- **Per-App Background Internet Blocker:** Automatically drops background packets the instant a protected app leaves the foreground (zero-polling `wm_set_resumed_activity` event tracking + isolated `iptables`/`ip6tables` `-m owner` + upper `CONNMARK 0x7ff00000` chains).
- **Per-App Foreground Speed Limiter:** Throttle download speed per app (`256 KB/s – 5 MB/s` quick presets or `128 KB/s – 8 MB/s` custom slider) using `ifb0` + `tc tbf` (zero-drop token bucket shaping, GRO-safe).
- **Wi-Fi / Mobile Data Split & Background Survival:** Apply an app's speed cap on **Mobile Data only**, **Wi-Fi + Mobile**, or **Wi-Fi only**, with live `ConnectivityManager` handover detection and automatic root battery-whitelist (`deviceidle` + `appops`) protection.

### 2. Inspector — Live eBPF Network & App Telemetry
- **Target & Listen:** Pick any installed app (or system UID) → **Listen & Open App** to trace its live connections in real time.
- **DNS & Endpoint Resolution:** UDP and DNS come from read-only kprobes on `udp_sendmsg` / `udpv6_sendmsg` (GKI 6.6), TCP from `sock/inet_sock_set_state` (IPv4/IPv6), with RFC 1035 DNS QNAME parsing.
- **Optional File & Process Tracking:** File opens come from a kprobe on `do_filp_open`, started programs from `sched/sched_process_exec`. The same path is reported at most once every 10 seconds per app.
- **Fallback:** If one of these probes is unavailable, the engine uses `raw_syscalls/sys_enter` for that part, which misses apps that KernelSU excludes from syscall tracing.
- **Human-Readable Summary:** Groups endpoints by **country (with flags)**, **organization/ISP** (`ipwho.is`), and **hostname** (`rDNS` + DNS QNAME), with expandable technical details and **SAF JSON export**.

- **Already-open connections:** On start, Inspector lists the app's existing TCP and connected UDP (QUIC) sockets, then keeps following them. Traffic on one UDP connection is summed into at most one event per second, and UDP loopback traffic other than DNS is left out.

### 3. Material 3 Expressive Interface (v6.1)
- **Four calm tabs:** *Guard*, *Apps*, *Inspector*, and *Settings* with a floating navigation bar, light/dark themes, and optional wallpaper-based dynamic color.
- **At-a-glance ring:** Guard shows how much traffic was throttled or blocked; Inspector shows the share of the most contacted country. Technical details stay one tap away.

### 4. Multi-Language Support
- Live in-app switching between **English** (default), **Turkish (`TR`)**, and **Spanish (`ES`)**.

---

## How It Works

```text
┌──────────────────────────────────────────────────────────────────────┐
│                         KernelSight Android App                      │
│   Jetpack Compose UI  ·  GuardSession  ·  DeviceDownloadShaper       │
└───────────────────────────────┬──────────────────────────────────────┘
                                │ su (root)
        ┌───────────────────────┴───────────────────────┐
        ▼                                               ▼
┌───────────────────────────┐             ┌────────────────────────────┐
│   Guard & Shaping Engine  │             │   eBPF Inspector Engine    │
│                           │             │                            │
│ • iptables / ip6tables    │             │ • librmx_ebpf_monitor.so   │
│   (-m owner, CONNMARK)    │             │ • Tracepoints + RingBuf    │
│ • ifb0 + tc tbf           │             │ • BPF_LINK_CREATE          │
│ • librmx_ebpf_guard.so    │             │ • TCP/UDP/DNS/Syscalls     │
└───────────────────────────┘             └────────────────────────────┘
```

### Project Structure
- **`ebpf-engine/`**
  - `guard.bpf.c` + `rmx_ebpf_guard.c` + `build_guard.py` → `BPF_PROG_TYPE_CGROUP_SKB` + `BPF_LINK_CREATE` background blocker & GRO-safe rate limiter (`librmx_ebpf_guard.so`).
  - `ratelimit.bpf.c` + `rmx_xt_limiter.c` + `build_limiter.py` → `xt_bpf` pinned eBPF rate-limiter engine (`librmx_xt_limiter.so`).
  - `monitor.bpf.c` + `rmx_ebpf_monitor.c` + `build_ebpf.py` → `BPF_PROG_TYPE_TRACEPOINT` + `BPF_PROG_TYPE_KPROBE` + `BPF_MAP_TYPE_RINGBUF` read-only TCP/UDP/DNS/syscall observer (`librmx_ebpf_monitor.so`).
- **`app/`**
  - Kotlin + Jetpack Compose + Material 3 Expressive (`minSdk 33`, `arm64-v8a`).

---

## Requirements

- **Android 13+** (`minSdk 33`), **ARM64 (`arm64-v8a`)**
- **Root access** via **KernelSU / KernelSU-Next** or **Magisk**
- Linux kernel with **eBPF + cgroup skb** support (tested on Android 15 / GKI 6.6 `6.6.118` with BTF enabled)
- `iptables` / `ip6tables` and `tc` (`iproute2`) available in root shell for Guard shaping rules

---

## Install

1. Download the latest `KernelSight-vX.Y.apk` from [**GitHub Releases**](https://github.com/husoelrey/kernelsight/releases/latest).
2. Install via Android package installer or ADB:
   ```bash
   adb install -r KernelSight-v6.3.apk
   ```
3. Open **KernelSight** and grant **Root (`su`)** permission when prompted by KernelSU / Magisk.

---

## Safety & Clean Teardown

- **Read-only system posture:** KernelSight never mounts `/system` or `/vendor` as writable and never writes to block devices.
- **No leftover rules:** Stopping Guard tears down its isolated `iptables`/`ip6tables` chains and `ifb0`/`tc` qdiscs; stopping Inspector closes the `BPF_LINK_CREATE` file descriptors so the kernel detaches the eBPF hooks immediately.

---

## Build from Source

Requires **JDK 21**, **Android SDK** (API 33+), and optionally **Android NDK** if rebuilding the native eBPF binaries.

```bash
# Optional: rebuild the eBPF engines from source (requires Android NDK)
python ebpf-engine/build_ebpf.py
python ebpf-engine/build_guard.py
python ebpf-engine/build_limiter.py

# Build Debug APK (requires JDK 21)
./gradlew assembleDebug
```
