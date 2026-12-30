#!/usr/bin/env bash
# Runs the tools/nptest mod (NoitaPatcher's DLL, recompiled) in the Linux build, with a save of its own.
#   CONFIG=<a save_shared/config.xml> tools/nptest.sh [binary] [display number]
set -euo pipefail
cd "$(dirname "$0")/.."
BIN=$(realpath "${1:-build/mina4mac}") N=${2:-95}
SRC=$(realpath "${NOITA_DIR:-.local-deps/noita-steam}") RUN=$PWD/build/nptest
rm -rf "$RUN"; mkdir -p "$RUN/game/mods"
for f in "$SRC"/*; do [ "$(basename "$f")" = mods ] || ln -s "$f" "$RUN/game/"; done
rm -f "$RUN/game/config.xml"; cp "$SRC/config.xml" "$RUN/game/"
cp -r tools/nptest "$RUN/game/mods/nptest"; mkdir "$RUN/game/mods/quant.ew"; cp -r "$SRC/mods/quant.ew/"{NoitaPatcher,ewext.dll} "$RUN/game/mods/quant.ew/"
S=$RUN/save/AppData/LocalLow/Nolla_Games_Noita; mkdir -p "$S/save00" "$S/save_shared"
echo '<Mods><Mod enabled="1" name="nptest" settings_fold_open="0" workshop_item_id="0" ></Mod></Mods>' >"$S/save00/mod_config.xml"
sed -E 's/mods_disclaimer_accepted="0"/mods_disclaimer_accepted="1"/; s/mods_sandbox_enabled="1"/mods_sandbox_enabled="0"/' "${CONFIG:?}" >"$S/save_shared/config.xml"
export NOITA_DIR=$RUN/game MINA4MAC_DATA=$RUN/save DISPLAY=:$N __EGL_VENDOR_LIBRARY_FILENAMES=/usr/share/glvnd/egl_vendor.d/50_mesa.json
Xvfb ":$N" -screen 0 1280x720x24 -nolisten tcp -extension GLX >/dev/null 2>&1 & X=$!
trap 'kill $P $X 2>/dev/null || true' EXIT
sleep 1
"$BIN" -no_logo_splashes -gamemode 0 >"$RUN/log.txt" 2>&1 & P=$!
for _ in $(seq $((${TIMEOUT:-100} * 2))); do
    grep -q '^done' "$RUN/game/nptest.txt" 2>/dev/null && break
    kill -0 $P 2>/dev/null || break
    sleep 0.5
done
xwd -root -silent 2>/dev/null | ffmpeg -loglevel error -y -f xwd_pipe -i - "$RUN/end.png" || true
kill $P 2>/dev/null || true
rc=0; wait $P 2>/dev/null || rc=$?
cat "$RUN/game/nptest.txt" || true
grep -q '^done' "$RUN/game/nptest.txt" && ! grep -q '^FAIL' "$RUN/game/nptest.txt" || { echo "FAILED (exit $rc), end of the log:"; tail -15 "$RUN/log.txt" | cut -c1-300; exit 1; }
