# KernelSight

**Read-only Android Root eBPF Inspector & Hardware Telemetry** built with Jetpack Compose (Material 3) and a zero-dependency Linux GKI 6.6 ARM64 eBPF engine (`BPF_MAP_TYPE_RINGBUF`).

## Architecture
- **`ebpf-engine/`**:
  - `monitor.bpf.c` — Kernel-side eBPF C program compiled with NDK Clang (`--target=bpfel`) attaching to `tp/raw_syscalls/sys_enter` (`openat`, `execve`, `connect`, `sendto`, `sendmsg`, `write` for UDP & RFC 1035 DNS QNAME decoding) and `tp/sock/inet_sock_set_state` (IPv4/IPv6 TCP with App UID).
  - `rmx_ebpf_monitor.c` — Zero-dependency ARM64 ELF64 loader & `mmap` ring-buffer consumer streaming NDJSON over `stdout`. Closing FDs automatically detaches and unloads all eBPF programs from the kernel.
  - `build_ebpf.py` — Compiles the eBPF ELF object and ARM64 userspace binary (`librmx_ebpf_monitor.so`).
- **`app/`**:
  - Kotlin + Jetpack Compose + Material 3 Android app (`minSdk 33`, `arm64-v8a`).
  - Uses KernelSU / Magisk `su` strictly in **read-only** mode (never writes to `/system`, `/vendor`, or block devices).
  - Multi-language UI: **English** (default), **Turkish**, and **Spanish**.
  - Live `sysfs`/`procfs` telemetry, per-app live traffic analytics, and SAF JSON log export.

## Build
```bash
# 1. Optional: rebuild eBPF engine from source (requires Android NDK)
python ebpf-engine/build_ebpf.py

# 2. Build Debug APK (requires JDK 21 + Android SDK)
./gradlew assembleDebug
```
