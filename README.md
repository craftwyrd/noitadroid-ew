# noitadroid-ew

**Noita on Android, natively, from your Steam copy, with support for mods' DLLs and Noita Entangled Worlds.** This is
a fork of [PepePondo/noitadroid](https://github.com/PepePondo/noitadroid), itself a fork of
[zhouwuqi/noitadroid](https://github.com/zhouwuqi/noitadroid), the native Android port of Noita, by zhouwuqi. The
original is for GOG's version; this fork is for **Steam's**. If you own Noita on GOG, use the original. Please report
problems with this fork here, not there.

The Windows game is statically recompiled to ARM64, with no emulator and no Wine or Proton. noitadroid is built on
[mina4mac](https://github.com/paulstraw/mina4mac), which does the same for Apple Silicon Macs.

**Online play** ([Noita Entangled Worlds](https://github.com/craftwyrd/noita_entangled_worlds)): the app joins a room
opened on a PC, by address; it can't open one, and Steam rooms don't work. Everyone needs the same version, which the
app's Multiplayer page names. Install the mod there, then **Build on this device**: the game's code is built with the
mod's DLLs, on the device, from the copy you installed. Such code runs somewhat slower, so without the mod the app builds
the faster kind. Other mods with DLLs don't work yet; Lua mods do.

What this fork changes:
- It builds Steam's `noita.exe` (build 17130612, Jan 25 2025) instead of GOG's: [docs/STEAM.md](docs/STEAM.md).
- A shape too complex for the game's own geometry code no longer closes the game; the game skips it.
- It installs next to the original, as `io.github.zhouwuqi.noitadroid.porthub`, with its own folder,
  `Internal storage/noitadroid-steam`.

[中文说明](README.zh-CN.md)

![Noita running natively on an AYANEO Pocket S Android handheld](docs/images/pocket-s.jpg)

Tested on a Retroid Pocket 5 (Snapdragon 865, 8 GB of RAM, Android 13), fullscreen at 1920×1080:
- 60 fps in the menu and about 60 at the start of a run; 30–55 fps in busy benchmark scenes.
- Sound (FMOD), the built-in gamepad and the touch controls work.
- Building the game on the device took 23 minutes.

Only the first areas have been played so far. The original was tested on an AYANEO Pocket S (the picture) and an OPPO
Find X9 Ultra. Reports are welcome.

> **The APK contains no game code.** You bring **your own copy of Noita from Steam**, and the app builds the game's
> native code from it, on your device: about 20 minutes, once. That code is made from the game, so it stays on your
> device: never share it. Nothing is downloaded or uploaded.

## Install

You need:
- **Noita for Windows from Steam**, build 17130612 (Jan 25 2025, the current one as of December 2026). Another build,
  or GOG's version, won't work: the recompiled code is for this one build.
- **An Android device:** arm64, Android 11 or later, OpenGL ES 3.0. The build needs a lot of memory: 8 GB of RAM or
  more is recommended (tested with 8 GB). About 3 GB of free storage while installing, 2 GB afterwards. A gamepad is
  recommended.
- **Optional, for sound:** FMOD Engine **2.01.x** for Android, which you download yourself from
  [fmod.com](https://www.fmod.com/download) (a free account): its license doesn't allow the app to include it.
  Without it, the game runs silently.

Then:
1. **Install the APK** from [Releases](https://github.com/craftwyrd/noitadroid-ew/releases/latest).
2. **Copy the game to the device.** On the PC, in Steam: right-click Noita, Manage, Browse local files. Copy
   everything in that folder into `Internal storage/noitadroid-steam/Noita`. You can also put it anywhere else and
   choose its `noita.exe` in the app.
3. **Open Noita (noitadroid).** Its first screen shows what's still missing:
   1. **All files access.** The app reads the game from shared storage and keeps saves there.
   2. **Build on this device.** The app builds the game's code from your copy (23 minutes on a Retroid Pocket 5). The
      processor runs at full speed and the device gets warm: plug in the charger and take it out of its case. You can
      use other apps meanwhile, but don't close Noita from the recent apps. If the build stops, the next one goes on
      where it left off.
   3. **Sound (optional).** Download **FMOD Engine 2.01.23 for Android** (`fmodstudioapi20123android.tar.gz`) from
      [fmod.com](https://www.fmod.com/download): the "FMOD Engine" section, not "FMOD Studio", with 2.01.23 picked in
      its version list. Put it in Download, and tap **Import**. The app restarts.
4. **Start Noita.** From then on, the app goes straight into the game.

An update of the app may ask to build the game's code again, when the code it needs has changed.

The APKs are signed with this repository's own key, so they don't update PortHub's: uninstall that one first.

## How it works

- **The game.** mina4mac's recompiler turns the 32-bit x86 `noita.exe` (and `msvcp120.dll`) into C, and clang
  compiles that C to ARM64.
- **On the device.** The app carries its own toolchain: clang and lld (LLVM 21), and Python 3.14 for the recompiler. It runs the recompiler on your files, compiles the 400 MB of C it makes, and links
  the game's library into the app's private storage.
- **The runtime.** It stands in for the Windows DLLs the game uses: kernel32 and the C runtime, plus bridges to
  native SDL2, LuaJIT (with its ARM64 JIT) and FMOD.
- **Graphics.** The game's desktop OpenGL 2.1 runs on [gl4es](https://github.com/ptitSeb/gl4es) over GLES 3.0.
- **The Android app.** SDL2's activity runs the game. Around it: the first screen, which installs and builds; a menu
  that slides in from the left edge; and the game and saves in shared storage, where you can copy them over USB.

## Playing

- **Controls.** A gamepad works as in the PC game, and touching the screen acts as the mouse.
- **The launcher.** The app opens on it: turn mods on, order, import (zip) or delete them, choose single player or
  online (Noita Entangled Worlds, through its proxy on a PC), set up the touch controls, then **Start game**.
- **Touch controls.** On-screen controls appear while you play: the left stick moves (up flies),
  the right stick aims and, pushed past its inner ring, fires. There are buttons for kick, throw, interact, inventory,
  previous and next item, pause, and the in-game menu; tapping an item slot selects it. In the menus and on the game over screen they go away, and while the inventory is
  open only its button stays. Touching anywhere else is still the mouse: click menus, drag items, or hold to fire at a spot.
- **The in-game menu.** Tap the touch controls' menu button, or swipe right from the middle of the screen's left edge. Gesture navigation's back swipe
  keeps the rest of that edge. The game pauses while the menu is open. The menu has:
  - **Saves.** Export to a zip laid out like the Windows game's `Nolla_Games_Noita` folder. Import from such a zip,
    from Android or Windows; the current save is kept as `save00.backup-<date>`, and the game restarts.
  - **Gamepad buttons.** Swap buttons (say A and B) for the game. The game's own settings can also rebind its
    actions.
  - **Touch controls.** On (the default), auto (hidden while a gamepad is connected) or off. Their size and
    opacity, which ones show, and **Edit layout**: drag them about over the paused game, and size or hide each one.
  - **Performance.** Which CPU cores the game's threads run on. By default the game's main thread has the fastest
    core, and one more simulation thread uses it while the main thread waits: on the Pocket S, about 20–30% faster
    than leaving it to Android, and a little hotter. It applies at once.
  - **FPS and temperatures.** A small display at the top of the screen.
  - **Language.** The app's own screens are in English; switch to Chinese here or on the first screen. The game
    has its own language setting.
- **Files** on the device:
  - `/sdcard/noitadroid-steam/Noita/`: the game.
  - `/sdcard/noitadroid-steam/save/AppData/LocalLow/Nolla_Games_Noita/`: the saves. Uninstalling keeps them.
  - `/sdcard/noitadroid-steam/noitadroid.log`: the game's log, also in `adb logcat -s noitadroid`.
  - `/sdcard/noitadroid-steam/build.log`: the last build's log.

## Troubleshooting

- **The build fails.** The first screen shows why; `/sdcard/noitadroid-steam/build.log` has the details. If the device ran
  out of memory, close other apps and build again: it goes on where it stopped.
- **The first screen says the version is wrong.** Your `noita.exe` isn't Steam's build 17130612.
- **The game slows down in busy places.** Noita is heavy on the CPU, and when it can't keep up it runs slower
  rather than dropping frames. Check the device's own performance mode (on the Pocket S, AYANEO's game window): a
  balanced mode caps the clocks.
- **No sound.** Import FMOD 2.01.x for Android (see above); other versions are refused.
- **Gamepad trouble.** Put an empty file named `debug_input` in `/sdcard/noitadroid-steam/`. The log then lists the
  gamepads and their axes.
- Anything else: look at the logs and open an issue.

## FAQ

### Does the APK contain the game?

No. It contains the recompiler, a compiler and the runtime: nothing from Noita and nothing from FMOD. The game's
code is made on your device from your own copy, so everyone builds their own. Please don't share the game's code
the app builds (it stays in the app's private storage), or APKs with game code inside.

### Does the GOG version work?

Not with this fork. The recompiled code is for one build of `noita.exe`. For GOG's, use
[the original](https://github.com/zhouwuqi/noitadroid).

### Are there Steam achievements, cloud saves or the Workshop?

No. Steam doesn't run on Android, and the game plays on without it, as it does on a PC.

### Will it run on my phone or handheld?

Probably, if it's arm64 with Android 11 or later, OpenGL ES 3.0 and enough memory for the build, but few devices
have been tested so far. Noita is heavy on the CPU, so a recent Snapdragon helps. Please open an issue
with how it went.

### Why does the build take so long?

The recompiler writes about 400 MB of C, and the device compiles it all with its own compiler. That takes about
16 minutes on a Snapdragon G3x Gen 2, and 23 on a Snapdragon 865, once.

### Do mods work?

The game's own Lua mod support runs (it loads its built-in mods that way), but other mods haven't been tried much
on Android yet. Mods that need native DLLs, or the Steam Workshop, won't work.

### Can I use my PC save?

Yes, from the same version of Noita: zip the `save00` folder from `%USERPROFILE%\AppData\LocalLow\Nolla_Games_Noita`
and import it from the in-game menu, or copy it into the save folder on the device.

### Why does it need "All files access"?

So the game and saves can live in shared storage, where you copy them over USB and where they survive a reinstall.

## Building from source

On a Linux x86_64 PC (tested on Ubuntu 24.04):

```sh
sudo apt install git clang lld cmake ninja-build make openjdk-17-jdk libsdl2-dev libgles-dev libegl-dev
curl -LsSf https://astral.sh/uv/install.sh | sh        # uv runs the build scripts
sdkmanager "platform-tools" "platforms;android-36" "build-tools;36.0.0" "ndk;29.0.14206865"

git clone --recursive https://github.com/craftwyrd/noitadroid-ew
cd noitadroid-ew
mkdir -p .local-deps
ln -s "$ANDROID_HOME/ndk/29.0.14206865" .local-deps/ndk
echo "sdk.dir=$ANDROID_HOME" > android/local.properties
tools/android/deps.sh                         # gl4es and SDL2 for Android, into .local-deps
```

**The APK** (no game needed):

```sh
uv run tools/android/build_toolchain.py llvm ld sysroot python capstone pefile d8   # LLVM takes about an hour and 10 GB
git clone -b v2.2.2 https://github.com/craftwyrd/noita_entangled_worlds build/ew   # EW_VERSION in device_build.py
uv run tools/android/build_proxy.py --ew build/ew   # the multiplayer proxy; needs Rust with the target aarch64-linux-android
uv run tools/android/build_app.py --release   # build/android-app/noitadroid-<version>.apk
```

A release build is signed with the key named in `.local-deps/keys/release.properties` when there is one, else with
the debug key.

**A development build with the game inside**, built on the PC from your own game, for your own device only:

```sh
export NOITA_DIR=/path/to/steamapps/common/Noita
tools/android/setup_fmod.sh path/to/fmodstudioapi20123android.tar.gz   # optional: sound
for m in noita msvcp120; do uv run tools/discover.py $m; done   # once
uv run tools/build_all.py                     # recompiles the game to C (and builds the Linux version)
uv run tools/android/build_game.py            # build/android/noitadroid.apk: don't share it
```

More:
- [docs/ANDROID.zh.md](docs/ANDROID.zh.md) has the port's notes: its design, the build on the device, and device
  testing (in Chinese).
- [docs/README.mina4mac.md](docs/README.mina4mac.md) is mina4mac's README, for the recompiler and the macOS build.
- The runtime's tests run on the device too: `tools/android/build_tests.sh`, then `tools/android/device_check.sh`.

## Credits and license

- **mina4mac** by Paul Straw, the recompiler and runtime this port is built on. MIT.
- **In the app**, each under its own license; their texts are in the APK (`assets/toolchain.zip`, `licenses/`):
  [LLVM](https://llvm.org) (clang, lld; Apache-2.0 with LLVM exceptions), [CPython](https://python.org) (PSF),
  [capstone](https://www.capstone-engine.org) (BSD), [pefile](https://github.com/erocarrera/pefile) (MIT),
  Android's D8 and the NDK's sysroot and runtime libraries (Apache-2.0),
  [SDL2](https://libsdl.org) (zlib), [LuaJIT](https://luajit.org) (MIT) and
  [gl4es](https://github.com/ptitSeb/gl4es) (MIT), and the proxy of
  [Noita Entangled Worlds](https://github.com/craftwyrd/noita_entangled_worlds) (MIT or Apache-2.0).
- **FMOD** is under FMOD's own license, and you download it yourself.
- **noitadroid** by zhouwuqi, and its icon, and this fork's changes are MIT; see [LICENSE](LICENSE).

Noita is © Nolla Games. This project isn't affiliated with or endorsed by Nolla Games, Valve or Firelight
Technologies.
