# 进度与待办

更新于 2026-12-30。

## 现状

| 项目 | 状态 |
| --- | --- |
| APK 在手机上进入游戏 | 可以（骁龙 8 至尊版、16 GB，由用户确认）。帧率、触控、长时间稳定性还没有记录 |
| 手机上加载 DLL mod、联机 | **没测过** |
| Linux 版加载 `nsew_native.dll`、`noitapatcher.dll`、`ewext.dll` | 可以，`tools/nptest.sh` 全部通过 |
| Linux 版双人联机 | 可以。两个实例用 `quant.ew` 2.2.1，经两个 Windows 上的真实代理互相看见，移动后坐标同步。每次只跑了约一分钟，没测战斗、换层等 |
| 安卓版代理 | 没有，所以手机还不能独立联机 |

验证上的缺口：

- `ewext` 的逐函数对照（`DIFFTEST_MODULE=ewext tools/difftest.py --all`）1200 次全被跳过，没有起到验证作用。现有依据是新增指令测试（`insntest.py`，1518 次比对无失败）和联机实跑。
- 这轮改动后，游戏本体的 `difftest.py` 没有跑成：缺 `build/harness_all`，要先做一次不带 `--game-only` 的构建。

## 已知限制

- 只能加载构建时编译进去的 DLL。现在对应 `quant.ew` **2.2.1**，mod 的 DLL 一变就要重新构建 APK。
- 直接改机器码的功能无效，已知有 NoitaPatcher 的 `SilenceLogs`、`ForceLoadPixelScene`。
- mod DLL 抛出 C++ 异常时游戏会直接退出。
- LuaJIT FFI 不支持回调（把 Lua 函数转成 C 指针），会报普通的 Lua 错误；cdata 操作不进 JIT，比 PC 慢。
- 没有声音：构建时没加入 FMOD。许可证不允许附带，需自行下载 Android 版 2.01.23，见 `docs/ANDROID.zh.md`。
- 在手机上构建的公开版流程（`tools/android/device_build.py`）没有适配 mod DLL。

## 待办

建议的顺序，还没有逐项和用户确认：

1. **手机上测 DLL mod**：游戏目录换上 `quant.ew` 2.2.1，看能否加载。先借用电脑上的代理，这样能单独验证手机端的游戏部分。
   - 思路（未试过）：用 `adb reverse tcp:21251 tcp:21251` 把手机的 21251 端口接到电脑，不用改地址。
   - 需要改地址时，调试包可通过启动 intent 的 `noitadroid.env` 传 `NP_NOITA_ADDR=...`；App 界面里没有这个设置。
   - 记得把代理生成的 `files/system/player/tmp` 复制到手机的 mod 目录。
2. **安卓版代理**：把 `noita_proxy` 移植到安卓，先只做 IP 直连，不做 Steam。要解决界面、与游戏同时在后台运行、外观文件写到游戏的 mod 目录。
3. **其他 mod**：批量测纯 Lua mod；导入和管理界面；更多 DLL（如 `evaisa.mp` 的 8 个）。
4. **补限制**：C++ 异常、机器码补丁。

## 手机安装

1. 安装 `build/android/noitadroid.apk`，授予“所有文件访问权限”。
2. 把 Steam 版 Noita 文件夹的全部内容复制到“内部存储/noitadroid-steam/Noita”。
3. 日志在“内部存储/noitadroid-steam/noitadroid.log”。

## 用户已定的事

- 在现有项目上改，不重做；用 Steam 版。
- 先让手机版能加载 mod（含 DLL），再做联机。
- 用户会另建仓库存放本项目，还没给地址。
