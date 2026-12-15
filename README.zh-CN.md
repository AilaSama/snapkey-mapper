<p align="center"><img src=".github/readme/icon.png" width="96" alt="SnapKey Mapper icon"></p>

<p align="center">
  <a href="README.md">English</a> | <b>简体中文</b>
</p>

# SnapKey Mapper (Material 3 & Gemini Edition)

[![Latest release](https://img.shields.io/github/v/release/AilaSama/snapkey-mapper)](https://github.com/AilaSama/snapkey-mapper/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-green)](LICENSE)
[![Android 11+](https://img.shields.io/badge/Android-11%2B-3DDC84)](https://developer.android.com/)

基于 [Damien-llado/snapkey-mapper](https://github.com/Damien-llado/snapkey-mapper) 二次开发的开源改键工具：免 Root 将 OPPO **Snap Key（快捷键）**、一加 **Plus Key**（以及 ColorOS 其他系统按键日志事件）映射为任意应用、链接或系统快捷操作；**全新重构为 Material Design 3（Material You 动态取色）界面**，并针对 **ColorOS 17 / Android 17** 适配了基于 Shizuku 的原生 **Gemini 悬浮窗**唤醒方案。

> [!IMPORTANT]
> **实机验证说明**  
> 对 Gemini 浮窗唤醒的相关修改目前**仅在 OPPO Reno16 (`PMM110`, ColorOS 17.0.0.101 / Android 17) 上得到真机验证**。由于底层采用 Android AOSP 标准系统键码 `KEYCODE_ASSIST (219)`（短按与长按），未做机型硬编码，理论上兼容其他升级至 ColorOS 17 / OxygenOS 17（及 Android 12–17）的 OPPO / 一加 / Realme 设备，欢迎反馈实测结果。

**[下载最新 APK (Releases)](https://github.com/AilaSama/snapkey-mapper/releases/latest)** · [原版上游项目](https://github.com/Damien-llado/snapkey-mapper) · [第三方开源声明](THIRD-PARTY-NOTICES.md) · [反馈问题](https://github.com/AilaSama/snapkey-mapper/issues/new)

---

## 本版核心改动（相比上游原版）

1. **全新 Material Design 3（Material You）界面**
   * Android 12–17 自动接入系统壁纸 **Dynamic Color** 动态取色（完整明暗色阶），Android 11 自动回退到 M3 色板。
   * 全面采用 M3 `28dp` 超大圆角色调卡片、全胶囊（Pill）Filled / Tonal / Outlined 按钮、带选中勾选态的 M3 分段控件，以及跟随动态取色的手机插画动效。
   * 首页顶部卡片集成 **Shizuku 实时状态与一键授权胶囊**，状态变化即时刷新。
2. **「语音助手」菜单新增两个原生 Gemini 浮窗预设（适配 ColorOS 17 / Android 17）**
   * 在 Android 17 / ColorOS 17 上，传统第三方 `startActivity(ACTION_ASSIST / VOICE_COMMAND)` 已无法拉起原生 Gemini 悬浮窗。本版通过 **Shizuku** 发送系统级 `KEYCODE_ASSIST` 键码彻底解决：
     * **Gemini 浮窗 · 即圈即问 (219)**（`snapkey:gemini`）：执行 `input keyevent 219`，唤起原生 Gemini 底部悬浮窗与即圈即问。
     * **Gemini 浮窗 · 语音输入 (长按 219)**（`snapkey:gemini-voice`）：执行 `input keyevent --longpress 219`，直接唤起原生 Gemini 语音对话悬浮窗。
   * 两个预设均支持与内置动作「仅解锁时执行（`snapkey:unlocked-only`）」串联，防止放口袋误触。
3. **ColorOS 17 兼容增强与上游 Bug 修复**
   * **修复自定义 `intent:` 链接误识别 Bug**：修复原版 `Recipes.forLink()` 将所有自定义 `intent:` 链接误匹配为「给某人写邮件」（`gmail-compose-to-person`）的问题。
   * **补全包可见性与隐式 Intent 回退**：补充 `QUERY_ALL_PACKAGES` 与常见语音/助理 `<queries>`，并在隐式 Intent 启动失败时自动回退查询已导出组件。
   * **扩展 ColorOS 单行系统日志触发**：完整保留原版 `KEYCODE_ACTION_BUTTON_CLICK`（单击 / 双击 / 三击 / 长按）逻辑，同时支持 ColorOS 单行系统日志特征（例如 `PowerKey:onLongPress`）。

---

## 快速上手

### 1. 下载与安装
前往 [GitHub Releases](https://github.com/AilaSama/snapkey-mapper/releases/latest) 下载 APK：
* **`snapkey-mapper-gemini-full.apk`**：内置无线调试自动授权 `READ_LOGS`，无需电脑或 Shizuku 也能完成传统日志授权。
* **`snapkey-mapper-gemini-lite.apk`（极致精简，已装 Shizuku 用户强烈推荐）**：无网络权限、体积极小；授权 **Shizuku** 后直接通过 `uid 2000` 稳定监听日志并唤醒 Gemini，无需连接电脑 ADB。

> 若此前安装过原作者官方版，因签名不同，请先卸载原版再安装本版；本分支各版本之间均使用固定 Release 签名，支持直接覆盖升级。

### 2. 基础权限配置（ColorOS / OxygenOS）
1. 在系统 **应用信息 → 右上角 ⋮ → 允许受限设置**（侧载安装必需）。
2. 按应用引导开启 **悬浮窗（显示在其他应用上层）** 与应用权限中的 **后台弹出界面**。
3. **ColorOS 必设（防止切其他软件时按键无反应）**：前往 **应用信息 → 耗电管理**，开启 **「允许完全后台行为」**（若未放行，ColorOS 墓碑机制会在打开其他应用时冻结本进程，导致按键堆积、切回本应用才一次性触发）。
4. 授权 **Shizuku**（推荐：自动接管后台持久日志监听 + 唤醒 Gemini），或通过 Full 版内置无线调试 / 电脑 ADB 授权 `READ_LOGS`。

### 3. 启用 Gemini 悬浮窗预设（219 / 长按 219）
1. 在系统 **设置 → 应用 → 默认应用 → 数字助理应用** 选择 **Google**，并确认在 Google / Gemini 应用设置中数字助理已切换为 **Gemini**。
2. 安装并启动 **[Shizuku](https://shizuku.rikka.app/)**（免 Root，无线调试启动即可）。
3. 打开本应用，点击首页顶部卡片的 **「点击授权 Shizuku」**，变为 **「Shizuku 已就绪」** 即可。
4. 选择手势（如单击 / 双击 / 长按）→ **浏览快捷方式库 → 语音助手**，选用：
   * **Gemini 浮窗 · 即圈即问 (219)**
   * **Gemini 浮窗 · 语音输入 (长按 219)**

---

## 本地编译 / 自动构建

本项目已配置 GitHub Actions（`.github/workflows/build-apk.yml`），代码推送至 `main` 分支即自动运行单元测试并构建发布 Full / Lite APK。

本地构建（需要 JDK 17 与 Android SDK 35）：
```bash
./gradlew testFullDebugUnitTest assembleFullDebug assembleLiteDebug
```

---

## Contributors / 贡献者与致谢

* **[Damien-llado](https://github.com/Damien-llado)** — 原项目 [SnapKey Mapper](https://github.com/Damien-llado/snapkey-mapper) 作者
* **[AilaSama](https://github.com/AilaSama)** — 本分支维护者与真机适配验证
* **Gemini**（Google DeepMind）— 参与 ColorOS 17 / Android 17 唤醒机制分析、Shizuku `219` / `--longpress 219` 方案实现、Bug 修复及 Material Design 3 UI 重构
* 同样致谢原项目生态中的 **Claude**，以及 **[Shizuku](https://github.com/RikkaApps/Shizuku)** 等开源项目

---

## 许可证与免责声明

* 本项目遵循原仓库的 **MIT License** 开源，详见 [LICENSE](LICENSE)；第三方组件许可详见 [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md)。
* 本项目为独立开源社区修改版，与 OPPO、OnePlus、Google、Gemini 或上游原作者无官方隶属关系。
