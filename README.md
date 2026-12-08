# KernelSight

**Calm, read-only Android Root eBPF App Inspector & Device Monitor** built with Jetpack Compose (Material 3) and a zero-dependency Linux GKI 6.6 ARM64 eBPF engine (`BPF_MAP_TYPE_RINGBUF`).

## Highlights (v4.0)
- **Pick an App → Listen & Open:** Choose any installed app (with real icons), tap **Listen & Open App**, and use it normally while a lightweight **Foreground Service** listens quietly in the background using kernel-level `--uid` eBPF filtering (zero cross-app noise).
- **Countries, Companies & Servers:** Deduplicated, expandable cards with IP → Country Flag + City + Organization/ISP (`ipwho.is`) + Reverse DNS (`PTR`).
- **Progressive Disclosure UI:** Clean summary numbers up front (`Countries · Servers · Requests`); raw event streams, file/process access, CPU core bars, thermal sensors, and `/sys/fs/bpf` objects stay collapsed until you tap to expand.
- **Multi-Language:** English (default), Turkish (`TR`), and Spanish (`ES`) with instant live switching.
- **JSON Export:** Export structured session reports (`metadata`, `countries`, `servers`, `events`) via Android SAF.

## Architecture
- **`ebpf-engine/`**:
  - `monitor.bpf.c` — Kernel-side eBPF C program compiled with NDK Clang (`--target=bpfel`) attaching to `tp/raw_syscalls/sys_enter` (`openat`, `execve`, `connect`, `sendto`, `sendmsg`, `write` for UDP & RFC 1035 DNS QNAME decoding) and `tp/sock/inet_sock_set_state` (IPv4/IPv6 TCP with App UID).
  - `rmx_ebpf_monitor.c` — Zero-dependency ARM64 ELF64 loader & `mmap` ring-buffer consumer streaming NDJSON over `stdout`. Closing FDs automatically detaches and unloads all eBPF programs from the kernel.
  - `build_ebpf.py` — Compiles the eBPF ELF object and ARM64 userspace binary (`librmx_ebpf_monitor.so`).
- **`app/`**:
  - Kotlin + Jetpack Compose + Material 3 (`minSdk 33`, `arm64-v8a`), strictly **read-only** over KernelSU / Magisk `su`.

## Build
```bash
# 1. Optional: rebuild eBPF engine from source (requires Android NDK)
python ebpf-engine/build_ebpf.py

# 2. Build Debug APK (requires JDK 21 + Android SDK)
./gradlew assembleDebug
```
