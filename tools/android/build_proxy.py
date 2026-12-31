"""Builds the multiplayer proxy for the app: build/android/jniLibs/arm64-v8a/libewproxy.so.

It's Noita Entangled Worlds' own proxy (noita_proxy in its repository) without the window, Steam and voice chat. The
sources are copied to build/proxy, the parts that need those replaced by tools/android/proxy/overlay, so nothing
changes in that repository. The version is that of the copy: a room only takes players of its own version, and the
game needs the quant.ew the mod DLLs were recompiled from.

  uv run tools/android/build_proxy.py [--ew <noita_entangled_worlds>] [--host]

--host builds the test program (proxy/examples/join.rs) for this PC instead. Rust comes from .local-deps/rust (rustup
with the target aarch64-linux-android), else from PATH.
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

os.environ["NOITADROID_TARGET"] = "android"
sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import target  # noqa: E402

ROOT = target.ROOT
HERE = Path(__file__).resolve().parent / "proxy"
STAGE = ROOT / "build/proxy"
RUST = target.DEPS / "rust"
OUT = ROOT / "build/android/jniLibs/arm64-v8a/libewproxy.so"
TRIPLE, API = "aarch64-linux-android", 30
# From noita_proxy/src. net/ comes whole; the overlay then replaces its Steam and voice chat.
FILES = ("net.rs", "net", "lobby_code.rs", "paths.rs", "perks.rs", "game_settings.rs", "player_cosmetics.rs",
         "player_settings.rs", "util/lang.rs", "bookkeeping/save_state.rs", "bookkeeping/save_library.rs")


def copy(src: Path, dst: Path):
    """Only what changed, so cargo doesn't build everything again."""
    if src.is_dir():
        for f in sorted(src.iterdir()):
            if f.name != "target":
                copy(f, dst / f.name)
    elif not dst.exists() or dst.read_bytes() != src.read_bytes():
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, dst)


def stage(ew: Path) -> str:
    proxy = ew / "noita_proxy"
    if not (proxy / "Cargo.toml").exists():
        sys.exit(f"no noita_entangled_worlds in {ew}: give its folder with --ew")
    version = re.search(r'^version = "([^"]+)"', (proxy / "Cargo.toml").read_text(encoding="utf-8"), re.M).group(1)
    overlay = {f.relative_to(HERE / "overlay") for f in (HERE / "overlay").rglob("*.rs")}
    for name in FILES:
        src = proxy / "src" / name
        for f in sorted(src.rglob("*.rs")) if src.is_dir() else [src]:
            rel = f.relative_to(proxy / "src")
            if rel not in overlay:
                copy(f, STAGE / "src" / rel)
    copy(HERE / "overlay", STAGE / "src")
    copy(HERE / "stubs", STAGE / "stubs")
    copy(HERE / "examples", STAGE / "examples")
    copy(proxy / "assets/lang", STAGE / "assets/lang")
    copy(proxy / "assets/perks", STAGE / "assets/perks")
    copy(proxy / "tangled", STAGE / "tangled")
    copy(ew / "shared", STAGE / "shared")
    copy(ew / "LICENSE-MIT", STAGE / "LICENSE-MIT")  # for the APK's licenses (build_app.py)
    manifest = (HERE / "Cargo.toml.in").read_text().replace("@VERSION@", version)
    if not (STAGE / "Cargo.toml").exists() or (STAGE / "Cargo.toml").read_text() != manifest:
        (STAGE / "Cargo.toml").write_text(manifest)
        shutil.copyfile(proxy / "Cargo.lock", STAGE / "Cargo.lock")  # the proxy's own versions; cargo drops the rest
    return version


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--ew", type=Path, default=ROOT.parent / "noita_entangled_worlds")
    ap.add_argument("--host", action="store_true")
    args = ap.parse_args()
    version = stage(args.ew)
    env = dict(os.environ)
    cargo = "cargo"
    if (RUST / "cargo/bin/cargo").exists():
        env |= {"RUSTUP_HOME": str((RUST / "rustup").resolve()), "CARGO_HOME": str((RUST / "cargo").resolve())}
        cargo = str(RUST / "cargo/bin/cargo")
    if args.host:
        subprocess.run([cargo, "build", "--release", "--example", "join"], cwd=STAGE, env=env, check=True)
        print(STAGE / "target/release/examples/join")
        return
    clang = str(target.NDK_BIN / f"{TRIPLE}{API}-clang")
    under = TRIPLE.replace("-", "_")
    env |= {f"CC_{under}": clang, f"AR_{under}": str(target.NDK_BIN / "llvm-ar"),
            f"CARGO_TARGET_{under.upper()}_LINKER": clang,
            f"CARGO_TARGET_{under.upper()}_RUSTFLAGS": "-C link-arg=-Wl,-z,max-page-size=16384"}
    subprocess.run([cargo, "build", "--release", "--lib", "--target", TRIPLE], cwd=STAGE, env=env, check=True)
    OUT.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(STAGE / f"target/{TRIPLE}/release/libewproxy.so", OUT)
    print(f"{OUT.relative_to(ROOT)}: noita_proxy {version}, {OUT.stat().st_size / 1e6:.1f} MB")


if __name__ == "__main__":
    main()
