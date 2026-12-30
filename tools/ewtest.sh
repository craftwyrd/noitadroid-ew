#!/usr/bin/env bash
# Plays Noita Entangled Worlds (mods/quant.ew of the game directory) in the Linux build for SECONDS_ (60) seconds, with
# a save of its own, against a running noita_proxy at NP_NOITA_ADDR (127.0.0.1:21251). For a proxy on Windows run
# tools/ewtest/relay.py too. Log, screenshots and the game's logger.txt go to build/ewtest.
#   CONFIG=<a save_shared/config.xml> tools/ewtest.sh [binary] [display number]
set -euo pipefail
cd "$(dirname "$0")/.."
BIN=$(realpath "${1:-build/mina4mac}") N=${2:-96} DIR=${RUN_NAME:-ewtest}
SRC=$(realpath "${NOITA_DIR:-.local-deps/noita-steam}") RUN=$PWD/build/$DIR
rm -rf "$RUN"; mkdir -p "$RUN/game/mods"
for f in "$SRC"/*; do [ "$(basename "$f")" = mods ] || ln -s "$f" "$RUN/game/"; done
rm -f "$RUN/game/config.xml"; cp "$SRC/config.xml" "$RUN/game/"
cp -r "$SRC/mods/quant.ew" "$RUN/game/mods/"
S=$RUN/save/AppData/LocalLow/Nolla_Games_Noita; mkdir -p "$S/save00" "$S/save_shared"
echo '<Mods><Mod enabled="1" name="quant.ew" settings_fold_open="0" workshop_item_id="0" ></Mod></Mods>' >"$S/save00/mod_config.xml"
sed -E 's/mods_disclaimer_accepted="0"/mods_disclaimer_accepted="1"/; s/mods_sandbox_enabled="1"/mods_sandbox_enabled="0"/; s/application_pause_when_unfocused="1"/application_pause_when_unfocused="0"/' "${CONFIG:?}" >"$S/save_shared/config.xml"
export NOITA_DIR=$RUN/game MINA4MAC_DATA=$RUN/save DISPLAY=:$N __EGL_VENDOR_LIBRARY_FILENAMES=/usr/share/glvnd/egl_vendor.d/50_mesa.json
Xvfb ":$N" -screen 0 1280x720x24 -nolisten tcp -extension GLX >/dev/null 2>&1 & X=$!
trap 'kill $P $X 2>/dev/null || true' EXIT
sleep 1
"$BIN" -no_logo_splashes -gamemode 0 >"$RUN/log.txt" 2>&1 & P=$!
for i in $(seq $((${SECONDS_:-60} / 10))); do
    sleep 10
    xwd -root -silent 2>/dev/null | ffmpeg -loglevel error -y -f xwd_pipe -i - "$RUN/$i.png" || true
    kill -0 $P 2>/dev/null || break
done
if kill -0 $P 2>/dev/null; then echo "still running"; kill $P; wait $P 2>/dev/null || true
else rc=0; wait $P || rc=$?; echo "exited: $rc"; fi
tail -40 "$RUN/log.txt" | cut -c1-300
