# 参考资料与许可证调研（任务 7.9）

> 调研日期：2026-12-28
> 核实方式：逐个调用 GitHub REST API `GET https://api.github.com/repos/{owner}/{repo}` 读取 `license.spdx_id` 与 `stargazers_count`；无法直连的仓库（kkevsekk1/AutoX 本次读取返回不可用）以其仓库 README 的 License 章节为准。
> 结论：**本项目仅借鉴设计思路与接口模型，未复制任何第三方源码 / 资源 / 规则文件；主工程未引入任何 GPL / AGPL 依赖。**

## 1. AutoX.js（原 Auto.js 社区维护分支）

| 项目 | 值 |
|---|---|
| 仓库 | `kkevsekk1/AutoX`（旧地址 `hyb1996/Auto.js`）；新一代分支 `SuperMonster003/AutoJs6` |
| 许可证 | **GPL-2.0**（并因历史原因继承 `hyb1996/Auto.js` 的 **MPL-2.0 + 非商业性使用** 附加条款）|
| AutoJs6 | **MPL-2.0**（GitHub API 核实，spdx_id `MPL-2.0`，6842 stars）|
| 核实证据 | README License 章节原文：「本产品采用 GPL-V2 许可证」「由于历史原因还得遵循 autojs 项目的协议：基于 Mozilla Public License Version 2.0 并附加以下条款：非商业性使用」；AutoJs6 经 GitHub API 核实 |

**借鉴点（仅思路）**
- 无障碍服务驱动的「录制 → 回放」流程分层：采集层（AccessibilityEvent / AccessibilityNodeInfo）与执行层（`performAction(ACTION_CLICK)` 优先、坐标 `dispatchGesture` 兜底）。
- 节点选择器模型：以 `viewIdResourceName` / `text` / `contentDescription` 作为定位条件，失败后回退到 `bounds` 中心坐标。
- 悬浮控制条用于录制中「结束 / 取消」的交互形态与授权引导流程。

**本项目对应实现（原创 Kotlin）**
- `a11y/MacroRecorder.kt`（`MacroRecorderState`：点击 / 滚动 / 窗口切换采集、滚动 500ms 合并、密码 / 可编辑框屏蔽）
- `a11y/MacroPlayer.kt`（节点匹配 + 上溯可点击父节点 + `findByPoint` 兜底 + `dispatchGesture`）
- `a11y/MacroOverlay.kt`（`TYPE_ACCESSIBILITY_OVERLAY` 悬浮条，通过 `createWindowContext(Display.DEFAULT_DISPLAY, TYPE_ACCESSIBILITY_OVERLAY, null)` 获取 WindowManager）

**合规**：GPL-2.0 具有传染性，**不得**将 AutoX.js 代码 / 资源 / 衍生脚本复制、链接进本项目；本项目仅参考其公开文档与 README 描述的交互模型，代码独立实现。

## 2. GKD

| 项目 | 值 |
|---|---|
| 仓库 | `gkd-kit/gkd` |
| 许可证 | **GPL-3.0**（GitHub API 核实，spdx_id `GPL-3.0`，46957 stars）|

**借鉴点（仅思路）**
- 无障碍节点的「选择器快照」思路：以节点属性组合描述目标（本项目简化为 `NodeSelector(viewId / text / desc)` + `NodeBounds` 快照）。
- 权限缺失时的安全降级：不因 `SecurityException` 崩溃、不无限重试，转为界面提示与引导（本项目在 `ShortcutScanner` 与 `MacroSession` 中采用同类原则）。
- 无障碍服务保活 / 重建后的状态恢复：本项目在 `SaoMaAccessibilityService.onServiceConnected` 中恢复录制态并重挂悬浮条。

**本项目对应实现（原创 Kotlin）**
- `a11y/MacroPlayer.kt`（`findNode` / `matchesNode` / `findByPoint`）
- `data/model/MacroStep.kt`（`NodeSelector`、`NodeBounds`、`ScrollDirection`）
- `scanner/ShortcutScanner.kt`（普通模式下跳过扫描并降级为内置模板，不抛出异常）

**合规**：GPL-3.0 代码 / 订阅规则 JSON 均未复制、未引入；若未来复用 GKD 规则格式须单独评估许可证。

## 3. WheelPickerCompose

| 项目 | 值 |
|---|---|
| 仓库 | `commandiron/WheelPickerCompose`（规范仓库；设计文档中写的 `jackhopner/WheelPickerCompose` 其 API 返回 MIT、0 star，README 的依赖坐标仍为 `com.github.commandiron:WheelPickerCompose`，以 `commandiron/WheelPickerCompose` 为准）|
| 许可证 | **Apache-2.0**（GitHub API 核实，spdx_id `Apache-2.0`，623 stars）|

**借鉴点（仅思路）**
- 滚轮「最近项吸附 + 首尾循环 + 距中心越远缩放越小」的几何映射与松手后弹簧动画。
- 选中项变化的反馈节流（越项 tick / 吸附 snap）。

**本项目对应实现（原创 Kotlin，未引入该库依赖）**
- `ui/wheel/WheelMath.kt`（弧线角度 ↔ 条目索引映射、吸附索引、循环取模、距中心衰减的缩放系数；`WheelMathTest` 覆盖）
- `ui/wheel/WheelScreen.kt`（Canvas 沿弧线绘制 + 手势状态机 + 中央焦点放大）
- `fx/SaoMaFx.kt`（SoundPool tick/snap/expand/launch + `VibrationEffect`，30ms 节流；`FeedbackControllerTest` 覆盖）
- `ui/wheel/RecentDrop.kt`（顶部水滴式最近使用容器，Path 轮廓 + 高光渐变）

## 4. 本项目实际使用的第三方依赖（均为 Apache-2.0）

| 依赖 | 许可证 |
|---|---|
| AndroidX / Jetpack Compose / Room / DataStore / Lifecycle / Core-SplashScreen / Navigation | Apache-2.0 |
| Kotlin 标准库 / kotlinx.coroutines / kotlinx.serialization | Apache-2.0 |
| AGP / Gradle | Apache-2.0 |

无 GPL / LGPL / AGPL / MPL / 商业授权依赖；`gradle/libs.versions.toml` 中无任何来路不明的依赖。

## 5. 结论与自查清单

- [x] 三份调研（AutoX.js、GKD、WheelPickerCompose）均已核实许可证并记录借鉴点
- [x] 主工程 `app/src` 与 `app/src/main/res` 中无来自上述 GPL 项目的源码、规则、图标或文案
- [x] 主工程 `app/src/main/assets/catalog.json` 为本项目自研内置目录（数据来自 2026-12-28 真机验证，见 `docs/verify/task-2.4-device-verification.md`）
- [x] Logo / 音效 / 图标均为本项目自生成（`tools/gen_logo.ps1`、`tools/gen_sounds.py`）
