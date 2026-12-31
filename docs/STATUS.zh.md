# 进度与待办

更新于 2026-12-31。

## 现状

| 项目 | 状态 |
| --- | --- |
| APK 在手机上进入游戏 | 可以（骁龙 8 至尊版、16 GB，由用户确认）。帧率、触控、长时间稳定性还没有记录 |
| 启动界面、触控按键 | 已实现，在安卓模拟器（2400×1080）上逐项测过，**真机没测过** |
| 手机上加载 DLL mod、联机 | 模拟器上可以：手机端用自己的代理加入 Windows 代理开的房间，和另一名玩家互相看见，移动同步，退出游戏后仍在房间并能重新进入。**真机没测过**，也没测战斗、换层、长时间游玩 |
| Linux 版加载 `nsew_native.dll`、`noitapatcher.dll`、`ewext.dll` | 可以，`tools/nptest.sh` 全部通过 |
| Linux 版双人联机 | 可以。两个实例用 `quant.ew` 2.2.2，经两个 Windows 上的真实代理互相看见，移动后坐标同步。每次只跑了约一分钟，没测战斗、换层等 |
| 安卓版代理 | 有，`libewproxy.so`（2.2.2）。只能加入房间，不能开房；不含 Steam 和语音 |

验证上的缺口：

- `ewext` 的逐函数对照（`DIFFTEST_MODULE=ewext tools/difftest.py --all`）1200 次全被跳过，没有起到验证作用。现有依据是新增指令测试（`insntest.py`，1518 次比对无失败）和联机实跑。
- 这轮改动后，游戏本体的 `difftest.py` 没有跑成：缺 `build/harness_all`，要先做一次不带 `--game-only` 的构建。

## 性能（进行中）

用户实测：骁龙 8 至尊版，3200×1440，单机，地下丛林二十多帧（2026-12-31）。

- **联机版 APK 没有用上 PGO**：构建命令没带 `--pgo use`；加了也没用，因为每个函数入口的钩子检查改变了控制流，`tools/noitadroid.profdata` 对不上（抽查一个代码块，100 个函数全部不匹配）。要用就得在真机上重新训练（`tools/android/pgo_train.sh`）。
- **单机测试版** `build/android/noitadroid-solo1.apk`：`--hooks off` 加旧的训练数据（抽查 445 个函数，1 个不匹配）。不能加载带 DLL 的 mod，也不能联机。在 WSL 的 `~/noitadroid-solo` 里构建，步骤：`build_all.py --game-only --hooks off --lto off noita msvcp120`，再 `build_game.py --pgo use --no-apk`，再 Gradle。
- **两种核心的芯片**（8 至尊版是 6+2）现在也能选“超大核给主线程”和“超大核身兼两职”，默认后者。
- **分辨率**：性能设置里可选原生、1080p、720p，下次启动生效（`GameSurface.java`，`runtime/gles.c` 的 `NOITADROID_SIZE`）。
- 模拟器上验证过三档分辨率、触摸位置和丛林场景能运行。**真机帧率还没有结果**，核心分配只在 PC 上核对过算出来的核心集合。

## 启动界面和触控

设计预览在 `docs/previews/launcher-touch/index.html`，实现说明见 `docs/ANDROID.zh.md`。

- 点图标进启动界面：Mod、联机、触控、设置四页，点“启动游戏”才进游戏。
- 用户反馈过在手机上看不到触控按键。游戏状态标志经实测是对的，推测是“自动”模式把手机部件误认成手柄，**没有在那台手机上证实**。现在默认“总是显示”，手柄识别也收紧了。
- 联机页：填游戏名、房间 IP 或域名、端口（默认 5123，UDP），加入房间后看到玩家列表，再启动游戏。
- 联机页的“联机 mod”卡片：显示已装版本和 App 支持的版本，打开页面时查一次 GitHub 上的最新发布，也可以手动检查；版本不对时一键下载安装 App 支持的那一版。电脑端发布新版后仍要重新构建 APK，卡片会提示。模拟器上测过，真机没测。国内直连 GitHub 常断，失败后要手动重试。
- 游戏设置丢失：Noita 只在正常退出时写 `config.xml`，手机上通常是直接结束进程。现在切到后台和“退出到启动界面”时会让游戏先写一次，模拟器上已验证。
- 游戏内菜单打开时游戏不再停住，只变暗、不收输入；导出存档和退出、重启前才短暂停住。模拟器上测过，真机没测。
- 每次启动都弹欢迎页（Welcome to the Noita 1.0 Beta）是另一个原因：游戏目录里缺 `_version_hash.txt`，复制游戏时要复制全部文件。
- 游戏图片混进手机相册：启动界面会在 `noitadroid-steam` 和用户另选的游戏目录里建 `.nomedia` 并触发一次重新扫描。模拟器（Android 16）上收录的 142 张变为 0；真机没测。目录仍放在共享存储，不搬到 `Android/data`：那里别的文件管理器进不去，卸载还会删掉存档。
- 修了 Steam 版存档导入导出：以前找错了目录（`noitadroid` 而不是 `noitadroid-steam`）。
- 模拟器不支持构建时启用的 `ldapr` 指令，游戏会以 SIGILL 退出。测试时把 `libmain.so` 里的 `ldapr` 换成 `ldar` 并重新签名即可，正式 APK 不受影响。

## 已知限制

- 只能加载构建时编译进去的 DLL。现在对应 `quant.ew` **2.2.2**，mod 的 DLL 一变就要重新构建 APK：先 `uv run tools/discover.py <模块>`（`build_all.py` 不会自动重新分析），再按顺序构建 Linux 版、代理、安卓版。
- 直接改机器码的功能无效，已知有 NoitaPatcher 的 `SilenceLogs`、`ForceLoadPixelScene`。
- mod DLL 抛出 C++ 异常时游戏会直接退出。
- LuaJIT FFI 不支持回调（把 Lua 函数转成 C 指针），会报普通的 Lua 错误；cdata 操作不进 JIT，比 PC 慢。
- 声音要用户自己导入 FMOD：在「设置」页打开 fmod.com，下载 Android 版 FMOD Engine 2.01.23，再点导入，见 `docs/ANDROID.zh.md`。没导入时静音。Steam 版导入真 FMOD 后能否出声**还没测过**。
- 公开版（Releases 里的 APK，在手机上构建）支持联机，但只认 `device_build.py` 里写定的那一版 `quant.ew`，其他带 DLL 的 mod 不支持。装过联机版构建后，单机也用这份较慢的代码；要换回单机版，得删掉 `quant.ew` 并重装 App 再构建。
- 发版需要仓库 secrets `SIGNING_KEYSTORE_BASE64`、`SIGNING_KEYSTORE_PASSWORD`。工具链存在 `toolchain-*` 预发布里，不要删，否则下次发版要重新编译几小时。

- 联机时停住 8 秒以上会让帧率崩掉的 bug 已在联机 mod v2.2.2 修好（`player_sync.lua` 把 fps 下限设为 1，以前算出 0，`ewext` 拿它做除数得到 NaN/inf）。用正式发布的 2.2.2 在 Linux 双开复测，停 15 秒后两边都恢复。真机和切到后台没测；`diff_model.rs:1912` 的除法本身没加防护。

## 待办

建议的顺序，还没有逐项和用户确认：

1. **真机上测联机**：用新 APK 加入电脑开的房间，看能否互相看见、帧率如何。
2. **手机开房**：现在只能加入。
3. **其他 mod**：批量测纯 Lua mod；更多 DLL（如 `evaisa.mp` 的 8 个）。
4. **补限制**：C++ 异常、机器码补丁。

## 手机安装

1. 安装 `build/android/noitadroid.apk`，授予“所有文件访问权限”。
2. 把 Steam 版 Noita 文件夹的全部内容复制到“内部存储/noitadroid-steam/Noita”。
3. 打开 App，在“设置”页右上角可切换中文；在“Mod”“联机”页选好后点“启动游戏”。
4. 日志在“内部存储/noitadroid-steam/noitadroid.log”。

## 用户已定的事

- 在现有项目上改，不重做；用 Steam 版。
- 先让手机版能加载 mod（含 DLL），再做联机。
- 仓库是 <https://github.com/craftwyrd/noitadroid-ew>。
- 手机联机不要 Steam，只用 IP 加端口。用户以后可能做联机大厅并提供 frp 之类的转发，现在不做；房间用的是 QUIC，转发时要转 UDP。
