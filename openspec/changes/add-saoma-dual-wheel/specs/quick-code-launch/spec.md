# quick-code-launch

## ADDED Requirements

### Requirement: 按条目类型统一启动
应用 SHALL 通过统一的 `LaunchDispatcher` 启动条目：`INTENT` 条目通过显式 `Intent`（action + component + extras + flags，含 `FLAG_ACTIVITY_NEW_TASK`）启动，`DEEPLINK` 条目通过 `ACTION_VIEW` `Intent`（带 `FLAG_ACTIVITY_NEW_TASK`）启动，`SHORTCUT` 条目通过 `LauncherApps.startShortcut` 启动（仅当具备快捷方式宿主权限），宏条目通过无障碍回放执行；启动前 SHALL 校验目标可用性（已安装、已启用）。

#### Scenario: 启动微信扫一扫
- **WHEN** 用户对「微信扫一扫」条目执行启动且微信已安装
- **THEN** 应用以显式 Intent（action `com.tencent.mm.ui.ShortCutDispatchAction`、component `com.tencent.mm/.ui.LauncherUI`、extra `LauncherUI.Shortcut.LaunchType=launch_type_scan_qrcode`）启动并进入微信扫一扫，轮盘收起不阻塞

#### Scenario: 显式 Intent 因组件未导出被拒
- **WHEN** 显式 Intent 启动抛出 `SecurityException`（如组件未导出）
- **THEN** 应用记录失败并按条目 `fallbacks` 降级尝试，不崩溃

#### Scenario: 目标应用未安装
- **WHEN** 用户尝试启动一个目标应用未安装的条目
- **THEN** 不启动并提示「未安装 XX」

#### Scenario: 宏条目启动
- **WHEN** 用户启动一个宏条目且无障碍服务已开启
- **THEN** 应用退到后台并开始按步骤回放该宏

### Requirement: 启动失败逐级降级
任一入口启动失败时，应用 SHALL 按 `快捷方式 → DeepLink → 目标应用首页` 顺序降级尝试，全部失败时 SHALL 提示失败原因并引导用户通过「自定义 + 录制宏」补齐；任何启动异常 SHALL NOT 导致应用崩溃。

#### Scenario: 快捷方式启动被拒
- **WHEN** `LauncherApps.startShortcut` 抛出 `SecurityException` 或启动未成功
- **THEN** 自动回退到 DeepLink；若仍失败则打开目标应用首页

#### Scenario: 全部失败
- **WHEN** 三级路径都失败
- **THEN** 显示 Snackbar 提示并给出「录制宏」操作入口

#### Scenario: 目标 App scheme 失效
- **WHEN** DeepLink 的 `resolveActivity` 返回 null
- **THEN** 跳过 DeepLink 尝试下一级，不抛出未捕获异常

### Requirement: 最近使用与「最新」记录
应用 SHALL 仅在启动成功后记录条目的 `lastUsedAt` 与 `useCount`，并以 `lastUsedAt` 最大且可用的条目作为「最新（最近使用）扫一扫 / 码」；该条目 SHALL 展示在顶部水滴容器中并作为轮盘展开时的默认居中项；该记录 SHALL 跨进程持久化（Room）。

#### Scenario: 成功启动后更新
- **WHEN** 用户成功启动「支付宝付款码」
- **THEN** 该条目成为最新条目，显示在顶部水滴容器内，下次展开右轮盘默认居中于它

#### Scenario: 失败不更新
- **WHEN** 启动「微信扫一扫」失败
- **THEN** 不更新最近使用记录

#### Scenario: 最新条目被禁用
- **WHEN** 最近使用的条目被用户禁用或目标应用被卸载
- **THEN** 「最新」回退到下一个最近可用条目，顶部水滴容器随之更新

### Requirement: 启动失败与系统限制提示
当启动被系统后台限制拦截或目标未进入前台时，应用 SHALL 提示可能的原因（后台弹出界面 / 自启动 / 电池优化）并给出前往设置的入口。

#### Scenario: 后台弹出被拦截
- **WHEN** 启动异常且未检测到目标应用进入前台
- **THEN** 提示用户检查系统的「后台弹出界面」或「自启动」权限并提供跳转按钮
