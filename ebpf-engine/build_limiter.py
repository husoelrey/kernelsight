import os
import shutil
import subprocess
from pathlib import Path

DIR = Path(__file__).resolve().parent
NDK_BIN = Path(os.environ["LOCALAPPDATA"]) / "Android/Sdk/ndk/30.0.14904198/toolchains/llvm/prebuilt/windows-x86_64/bin"
CLANG = NDK_BIN / "clang.exe"
CLANG_ARM64 = NDK_BIN / "aarch64-linux-android35-clang.cmd"
JNILIBS = DIR.parent / "app/src/main/jniLibs/arm64-v8a"


def run(cmd):
    print("+", " ".join(str(c) for c in cmd))
    subprocess.run([str(c) for c in cmd], check=True)


def main():
    bpf_c = DIR / "ratelimit.bpf.c"
    bpf_o = DIR / "ratelimit.bpf.o"
    bpf_h = DIR / "ratelimit_bpf_obj.h"
    src_c = DIR / "rmx_xt_limiter.c"
    out_android = DIR / "librmx_xt_limiter.so"

    run([
        CLANG, "--target=bpfel", "-O2", "-g", "-Wall", "-Wextra",
        "-Wno-unused-parameter", "-c", bpf_c, "-o", bpf_o
    ])

    data = bpf_o.read_bytes()
    lines = [
        "#ifndef RATELIMIT_BPF_OBJ_H",
        "#define RATELIMIT_BPF_OBJ_H",
        "#include <stdint.h>",
        f"static const uint8_t ratelimit_bpf_obj[{len(data)}] = {{",
    ]
    for i in range(0, len(data), 16):
        chunk = ", ".join(f"0x{b:02x}" for b in data[i:i + 16])
        lines.append(f"    {chunk},")
    lines.append("};")
    lines.append("#endif")
    bpf_h.write_text("\n".join(lines) + "\n", encoding="utf-8")

    run([CLANG_ARM64, "-O2", "-Wall", "-Wextra", "-fPIE", "-pie", src_c, "-o", out_android])
    JNILIBS.mkdir(parents=True, exist_ok=True)
    shutil.copy2(out_android, JNILIBS / "librmx_xt_limiter.so")
    print(f"SUCCESS: {JNILIBS / 'librmx_xt_limiter.so'} ({out_android.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
