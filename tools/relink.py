"""Link build/mina4mac again from the objects of the last tools/build_all.py (ThinLTO, as it does).
  uv run tools/relink.py [module ...]     default: noita msvcp120
"""
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import target  # noqa: E402
from build_all import GEN, GLES, LAUNCHER, LTO_CACHE, LUA, LUAJIT_LIB, ROOT, SDL, _sdl_config  # noqa: E402
from pe import build_dir  # noqa: E402

objs = [o for m in (sys.argv[1:] or ["noita", "msvcp120"]) for o in sorted((build_dir(m) / "gen").glob("chunk*.o"))]
objs += [GEN / (Path(n).stem + ".o") for n in ("table.c", "rt.c", *LAUNCHER, *SDL, *LUA, *GLES, "sdl2_gen.c", "gl_gen.c")]
LTO_CACHE.mkdir(parents=True, exist_ok=True)
subprocess.run([*target.cc(), *target.linker(), "-flto=thin", *target.lto_cache(LTO_CACHE), *map(str, objs), str(LUAJIT_LIB),
                *_sdl_config("--libs"), *target.gl_libs(), *target.gl_wrap_flags(), *target.sys_libs(), "-o", str(ROOT / "build/mina4mac")], check=True)
