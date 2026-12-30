"""Run a mod's recompiled DLL (runtime/dll_test.c): builds the nsew module into build/dlltest and writes what it
returns to build/dlltest.txt. tools/dlltest.ps1 writes the same from the real DLL on Windows.

  uv run tools/discover.py nsew && uv run tools/build_all.py --lto off nsew     (in a tree of its own: it replaces build/gen_all)
  uv run tools/dlltest.py
"""
import hashlib
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import target  # noqa: E402
from build_all import GEN, GLES, LAUNCHER, LUA, LUAJIT_LIB, ROOT, SDL  # noqa: E402
from lift import Program  # noqa: E402
from pe import MODULES, build_dir, game_dir, load  # noqa: E402

REFERENCE = "ffa33d9acc9803ca3b213f6649325c42a6060b7e7f320eed6803c3b289b65167"  # tools/dlltest.ps1's output, from Windows
exe, out = ROOT / "build/dlltest", ROOT / "build/dlltest.txt"
objs = [GEN / (Path(n).stem + ".o") for n in (*LAUNCHER, *SDL, *LUA, *GLES, "sdl2_gen.c", "gl_gen.c", "rt.c", "table.c") if n != "main.c"]
objs += sorted((build_dir("nsew") / "gen").glob("chunk*.o"))
subprocess.run([*target.cc(), *target.linker(), "-O2", "-g", *target.platform_cflags(), *target.runtime_includes(ROOT / "runtime"),
                str(ROOT / "runtime/dll_test.c"), *map(str, objs), str(LUAJIT_LIB), *target.sdl_libs(), *target.gl_libs(),
                *target.gl_wrap_flags(), *target.sys_libs(), "-o", str(exe)], check=True)
file, base = MODULES["nsew"]


def hookable():
    """function:bytes for every function whose first instructions MinHook could move (5 bytes without relative jumps)."""
    p = Program("nsew")
    for a in sorted(s for s in p.all_starts | p.direct_calls if p.t_lo <= s < p.t_hi):
        n = 0
        while n < 5 and a + n in p.insns and (n == 0 or a + n not in p.all_starts):
            size, m, op = p.insns[a + n]
            if m.startswith("j") or m in ("call", "ret", "int3"):
                break
            n += size
        if n >= 5:
            yield f"{a:x}:{n}"


def run(out, *hooks):
    r = subprocess.run([str(exe), str(game_dir() / "noita.exe"), str(game_dir() / file), f"{base:x}", f"{load('nsew').entry:x}", *hooks],
                       capture_output=True, text=True)
    lines = [ln for ln in r.stdout.splitlines() if ln[:1].isdigit()]  # not gl4es's banner
    out.write_text("".join(ln + "\n" for ln in lines))
    sha = hashlib.sha256(out.read_bytes()).hexdigest()
    print(f"{out.name}: exit {r.returncode}, {len(lines)} cases, {'same as Windows' if sha == REFERENCE else 'DIFFERENT ' + sha}")
    print("".join("  " + ln + "\n" for ln in r.stderr.splitlines() if "EGL" not in ln), end="")
    return r.returncode == 0 and sha == REFERENCE


ok = run(out) & run(out.with_name("dlltest-hooked.txt"), *hookable())
sys.exit(not ok)
