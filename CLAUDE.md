# CLAUDE.md

本项目让 PC 版 Noita（Steam build 17130612）在安卓上原生运行，并支持带 DLL 的 mod，最终目标是在手机上玩联机 mod Noita Entangled Worlds（`quant.ew`）。

fork 关系：`zhouwuqi/noitadroid`（GOG 版）→ `PepePondo/noitadroid`（Steam 版，remote `porthub`）→ 本项目（分支 `mod-dlls`）。

**当前进度、已知限制和待办见 `docs/STATUS.zh.md`，开始工作前先读。**

## 规则

- `noita.exe` 等游戏文件、由它们生成的 C 代码和 APK 都含游戏代码：不提交、不上传、不分发。它们都在被忽略的 `build/`、`.local-deps/` 里。
- 只推送到 `origin`（<https://github.com/craftwyrd/noitadroid-ew>，默认分支 `mod-dlls`），用户要求时才推。不推送到 `porthub`、`upstream`。
- 发版：推 `vX.Y.Z` 标签，`.github/workflows/release.yml` 自动构建并发布。只发不含游戏代码的公开版（`build_app.py`，用户在手机上用自己的游戏和 `quant.ew` 构建，支持联机）。`build_game.py` 做的 APK 含游戏代码，不能放进流水线或 Releases。
- 公开版支持的联机版本写在 `tools/android/device_build.py` 的 `EW_VERSION` 和 `MOD_DLLS`，升级步骤见 `docs/ANDROID.zh.md`。
- 联机 mod 和代理的源码在另一个仓库 `D:\Cage\save\noita_entangled_worlds`，有自己的 CLAUDE.md。

## 原理

`noita.exe` 和 DLL（32 位 x86）→ `tools/discover.py` 找函数 → `tools/lift.py` 转成 C → clang 编译。Windows API 由 `runtime/` 用宿主代码实现。生成的 C 不挑架构，所以逻辑可以先在 x86_64 Linux 上调试，再编译成 ARM64。

- **地址**：来宾内存是一整块 4 GB 映射，来宾地址 `a` 在宿主的 `MEM + a`。来宾指针始终是 32 位。
- **模块表**：`tools/pe.py` 的 `MODULES` 写死了文件和基址，mod 的 DLL 从 `0x12000000` 起。加新 DLL 要在这里登记并重新构建。
- **mod DLL**：`runtime/moddll.c` 在 `require`、`ffi.load` 时映射预先编译好的 DLL，并核对文件是否就是编译时的那一份。
- **钩子**：函数入口检查 `HOOKED[]`，识别 MinHook 写入的跳转指令。其他改机器码的做法不起作用。
- **LuaJIT**：使用宿主的 64 位 LuaJIT；`third_party/luajit.patch` 让 FFI 按 32 位 Windows 工作（指针 4 字节，存来宾地址，调用转给来宾代码）。补丁由 `build_all.py` 在构建副本上应用，不要直接改 `third_party/luajit` 子模块。
- **网络**：`runtime/ws2_32.c` 是真实套接字，但故意不解析域名，让游戏自带的在线功能保持关闭。
- **Rust DLL**：`runtime/win32_rust.c` 提供 Rust 标准库用到的 Win32 函数。

运行时各文件的说明见 `runtime/README.md`，安卓构建见 `docs/ANDROID.zh.md`，Steam 版差异见 `docs/STEAM.md`。

## 本机环境

| 位置 | 内容 |
| --- | --- |
| `D:\Cage\save\noitadroid` | 正式源码，git 在 Windows 上操作 |
| WSL Ubuntu `~/noitadroid-dll` | 构建树，所有构建和测试在这里跑。它的 git 停在旧提交，不要在里面提交 |
| WSL Ubuntu `~/noitadroid` | 未改动的基线，用来判断问题是否本来就有。`.local-deps`（SDK、NDK、JDK、Gradle、游戏副本）在这里，构建树用链接共享，不要删 |
| `~/noitadroid/.local-deps/noita-steam` | 游戏副本，其中 `mods/quant.ew` 是 2.2.2 |

改完源码后同步到构建树（在 WSL 里）：

```bash
rsync -rc --exclude build/ --exclude .local-deps/ --exclude .venv/ --exclude .git --exclude third_party/luajit \
  /mnt/d/Cage/save/noitadroid/ ~/noitadroid-dll/
```

- WSL 只有 16 GB 内存：设 `PYTHON_CPU_COUNT=5~6`，不要同时跑两个构建，否则会卡死。
- WSL 连 GitHub 和 services.gradle.org 经常超时。Gradle 已解压在 `.local-deps/gradle-9.6.1`，不要用 `gradlew`。
- WSL 自带环境变量 `NAME`，脚本不要用这个名字。

## 命令

都在 `~/noitadroid-dll` 下运行，先设：

```bash
export PATH=$HOME/.local/bin:$PATH PYTHON_CPU_COUNT=6
export NOITA_DIR=$HOME/noitadroid/.local-deps/noita-steam CONFIG=$HOME/noitadroid/.local-deps/config.xml
```

```bash
# Linux 版：完整构建约 9 分钟（复用 noita 的分析结果），只改 runtime/*.c 时用 relink
uv run tools/build_all.py --game-only --reuse noita noita msvcp120 nsew np ewext
uv run tools/relink.py noita msvcp120 nsew np ewext

# 安卓版：复用上面生成的 C 代码，约 8 分钟
export JAVA_HOME=$(realpath .local-deps/jdk)
uv run tools/android/build_proxy.py --ew /mnt/d/Cage/save/noita_entangled_worlds   # 联机代理，联机仓库或 overlay 改了才需要
uv run tools/android/build_game.py --no-apk
(cd android && ../.local-deps/gradle-9.6.1/bin/gradle -q assembleDebug)
# 产物 android/app/build/outputs/apk/debug/app-debug.apk，复制到 D 盘的 build/android/noitadroid.apk

# 测试
bash tools/nptest.sh       # 在游戏里测 NoitaPatcher、FFI、ewext、像素读写
bash tools/ewtest.sh       # 用完整的 quant.ew 连接正在运行的 noita_proxy（NP_NOITA_ADDR）
```

- `build_all.py` 改动了分析或转换逻辑时，去掉 `--reuse noita`。`msvcp120` 不能 `--reuse`，因为函数编号会变。
- 代理在 Windows 上时，WSL 里要同时运行 `python3 tools/ewtest/relay.py <端口> <Windows 的 python.exe>`。
- 测手机代理库：`build_proxy.py --host` 编译出 PC 上的测试程序 `join`，经 `tools/ewtest/relay_udp.py` 加入 Windows 代理开的房间。安卓模拟器里直接用 `10.0.2.2` 访问本机。
- 所有玩家的代理版本必须相同，手机代理的版本取自联机仓库的 `noita_proxy/Cargo.toml`。Rust 装在 `.local-deps/rust`。
- 玩家外观文件由代理写进它那份 mod 的 `files/system/player/tmp`。代理和游戏不共用 mod 目录时要复制过去，否则角色不显示。
- `tools/dlltest.py` 把 `nsew_native.dll` 与 Windows 上的真实输出对照。它会覆盖 `build/gen_all`，要在单独的树里跑（现有 `~/noitadroid-dlltest`）。
- `tools/check.sh` 是全套检查。`undnametest`（路径写死为 macOS）和 `gltest` 在 Linux 上本来就失败，不是回归。
