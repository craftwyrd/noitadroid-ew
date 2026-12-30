#!/usr/bin/env bash
# tools/perfbench on the Linux build: one scene once, with its own save (never the player's), under a private Xvfb.
#   tools/perfbench_linux.sh <binary> <tag> [display number]      SCENE=flood|heavy|jungle  FRAMES=<measured frames>
# Prints the summary, plus the main thread's per-frame CPU time (MINA4MAC_FRAMELOG). Rendering is Mesa's software
# rasteriser, so fps means little here: compare cpu_ms between builds.
set -euo pipefail
cd "$(dirname "$0")/.."
BIN=$(realpath "$1") TAG=$2 N=${3:-91}
SRC=$(realpath "${NOITA_DIR:-.local-deps/noita-steam}")
RUN=$PWD/build/perf/$TAG
rm -rf "$RUN"; mkdir -p "$RUN/game/mods" "$RUN/save"
for f in "$SRC"/*; do [ "$(basename "$f")" = mods ] || ln -s "$f" "$RUN/game/"; done  # the game itself is only read
rm -f "$RUN/game/config.xml"; cp "$SRC/config.xml" "$RUN/game/"
cp -r tools/perfbench "$RUN/game/mods/perfbench"
[ -z "${FRAMES:-}" ] || sed -i "s/^local FRAMES = [0-9]*/local FRAMES = $FRAMES/" "$RUN/game/mods/perfbench/init.lua"
echo "${SCENE:-flood}" >"$RUN/game/mods/perfbench/scene.txt"
S=$RUN/save/AppData/LocalLow/Nolla_Games_Noita; mkdir -p "$S/save00" "$S/save_shared"
echo '<Mods><Mod enabled="1" name="perfbench" settings_fold_open="0" workshop_item_id="0" ></Mod></Mods>' >"$S/save00/mod_config.xml"
sed -E 's/mods_disclaimer_accepted="0"/mods_disclaimer_accepted="1"/; s/mods_sandbox_enabled="1"/mods_sandbox_enabled="0"/; s/ vsync="[0-9]+"/ vsync="0"/; s/ framerate="[0-9]+"/ framerate="1000"/' \
    "${CONFIG:?a save_shared/config.xml to start from}" >"$S/save_shared/config.xml"
export NOITA_DIR=$RUN/game MINA4MAC_DATA=$RUN/save MINA4MAC_FRAMELOG=$RUN/game/perfbench_frames.txt DISPLAY=:$N
export __EGL_VENDOR_LIBRARY_FILENAMES=/usr/share/glvnd/egl_vendor.d/50_mesa.json
Xvfb ":$N" -screen 0 1280x720x24 -nolisten tcp -extension GLX >/dev/null 2>&1 & X=$!
trap 'kill $P $X 2>/dev/null || true' EXIT
sleep 1
"$BIN" -no_logo_splashes -gamemode 0 >"$RUN/log.txt" 2>&1 & P=$!
for _ in $(seq $((${TIMEOUT:-240} * 2))); do
    grep -q "PERFBENCH done" "$RUN/game/perfbench.txt" 2>/dev/null && break
    kill -0 $P 2>/dev/null || break
    sleep 0.5
done
xwd -root -silent 2>/dev/null | ffmpeg -loglevel error -y -f xwd_pipe -i - "$RUN/end.png" || true
kill $P 2>/dev/null || true; wait $P 2>/dev/null || true
echo "== $TAG"; sed 's/^PERFBENCH //' "$RUN/game/perfbench.txt" 2>/dev/null || { echo "no result"; tail -5 "$RUN/log.txt"; exit 1; }
stat() {  # the frames between the mod's marks
    awk "/^mark start/{on=1;next} /^mark end/{on=0} on&&/^f /{print \$$1}" "$RUN/game/perfbench_frames.txt" | sort -n |
        awk -v n="$2" '{v[NR]=$1; s+=$1} END{if(NR) printf "%s median %.2f mean %.2f p95 %.2f frames %d\n", n, v[int((NR+1)/2)], s/NR, v[int(NR*.95+.999)], NR}'
}
stat 2 work_ms; stat 3 cpu_ms
