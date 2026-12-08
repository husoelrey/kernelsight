import os
import subprocess
import sys
from pathlib import Path

DIR = Path(__file__).resolve().parent
NDK_BIN = Path(os.environ["LOCALAPPDATA"]) / "Android/Sdk/ndk/30.0.14904198/toolchains/llvm/prebuilt/windows-x86_64/bin"
CLANG = NDK_BIN / "clang.exe"
CLANG_ARM64 = NDK_BIN / "aarch64-linux-android35-clang.cmd"


def run(cmd):
    print("+", " ".join(str(c) for c in cmd))
    subprocess.run([str(c) for c in cmd], check=True)


def main():
    bpf_c = DIR / "monitor.bpf.c"
    bpf_o = DIR / "monitor.bpf.o"
    bpf_h = DIR / "monitor_bpf_obj.h"
    src_c = DIR / "rmx_ebpf_monitor.c"
    out_static = DIR / "rmx_ebpf_monitor_static"
    out_android = DIR / "librmx_ebpf_monitor.so"

    # 1. Compile kernel-side eBPF program
    run([
        CLANG, "--target=bpfel", "-O2", "-g", "-Wall", "-Wextra",
        "-Wno-unused-parameter", "-c", bpf_c, "-o", bpf_o
    ])

    # 2. Embed ELF object into C header
    data = bpf_o.read_bytes()
    lines = [
        "#ifndef MONITOR_BPF_OBJ_H",
        "#define MONITOR_BPF_OBJ_H",
        "#include <stdint.h>",
        f"static const uint8_t monitor_bpf_obj[{len(data)}] = {{",
    ]
    for i in range(0, len(data), 16):
        chunk = ", ".join(f"0x{b:02x}" for b in data[i:i + 16])
        lines.append(f"    {chunk},")
    lines.append("};")
    lines.append("#endif")
    bpf_h.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"Embedded {len(data)} bytes into {bpf_h.name}")

    # 3. Build static ARM64 binary (runs in QEMU Alpine initrd AND Android shell)
    run([
        CLANG_ARM64, "-O2", "-Wall", "-Wextra", "-static",
        src_c, "-o", out_static
    ])

    # 4. Build PIE dynamic ARM64 binary (packaged in APK jniLibs/arm64-v8a/librmx_ebpf_monitor.so)
    run([
        CLANG_ARM64, "-O2", "-Wall", "-Wextra", "-fPIE", "-pie",
        src_c, "-o", out_android
    ])

    print(f"SUCCESS:\n  {out_static} ({out_static.stat().st_size} bytes)\n  {out_android} ({out_android.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
