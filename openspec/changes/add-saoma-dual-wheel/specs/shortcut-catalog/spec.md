# shortcut-catalog

## ADDED Requirements

### Requirement: 内置主流扫一扫与码目录
应用 SHALL 通过 `assets/catalog.json` 内置主流应用入口目录，至少覆盖微信、支付宝、云闪付的扫一扫、付款码 / 收付款、乘车码、医保码（按应用实际可直达情况标注），并 SHALL 支持以 `SHORTCUT_ONLY` / `MACRO_HINT` 标记无法确认直达参数的条目。

#### Scenario: 首次启动加载内置目录
- **WHEN** 应用首次启动且目录初始化完成
- **THEN** 左侧轮盘至少出现微信扫一扫、支付宝扫一扫、云闪付扫一扫，右侧轮盘至少出现支付宝付款码、微信收付款、乘车码等对应条目

#### Scenario: 内置条目标记不可直达
- **WHEN** 某内置条目的直达参数未经验证或被标记为 `SHORTCUT_ONLY`
- **THEN** 该条目优先使用本机扫描到的快捷方式启动，否则提示用户录制宏

#### Scenario: 目标应用未安装
- **WHEN** 内置条目对应的应用未在本机安装
- **THEN** 该条目在轮盘中不可启动（灰显或隐藏）并可在管理页看到「未安装」状态

### Requirement: 初始化扫描本机长按快捷方式
应用 SHALL 在具备快捷方式宿主权限（`LauncherApps.hasShortcutHostPermission() == true`，即本应用为默认桌面）时，于首次初始化及本机应用变动时通过 `LauncherApps.getShortcuts` 扫描本机已安装应用的长按快捷方式（动态 / 静态 / 已固定），读取标签与启动 Intent，并把识别出的扫一扫 / 码类快捷方式自动加入对应轮盘；不具备该权限时 SHALL 跳过扫描并进入降级（内置模板目录 + 手动添加 / 宏），SHALL NOT 因 `SecurityException` 崩溃或反复重试。

#### Scenario: 扫描到扫一扫快捷方式
- **WHEN** 初始化扫描发现某应用的快捷方式标签为「扫一扫」或 id 命中扫码关键词
- **THEN** 该快捷方式以快捷方式类型自动加入左轮盘

#### Scenario: 扫描到码类快捷方式
- **WHEN** 初始化扫描发现某应用快捷方式标签为「收付款」「付款码」「乘车码」之一
- **THEN** 该快捷方式自动加入右轮盘

#### Scenario: 未命中关键词
- **WHEN** 扫描到的快捷方式标签不匹配任何扫 / 码关键词
- **THEN** 该快捷方式进入「待确认」列表而不出现在轮盘，等待用户确认

#### Scenario: 重复快捷方式
- **WHEN** 扫描结果与已有条目同包名且同快捷方式 id，或与内置条目对应同一能力
- **THEN** 合并为一条，不出现重复图标，并优先保留快捷方式启动指针

#### Scenario: 再次扫描保留用户调整
- **WHEN** 用户在管理页禁用了某扫描条目、修改其归类或调整顺序后应用再次初始化扫描
- **THEN** 用户的禁用、归类与排序保持不变

#### Scenario: 权限缺失或结果为空
- **WHEN** 应用缺少读取快捷方式所需权限或系统返回空列表
- **THEN** 扫描不崩溃，展示权限引导或提示用户可手动添加 / 录制宏补齐

#### Scenario: 普通 App 模式（无快捷方式宿主权限）
- **WHEN** 应用不是系统默认桌面，`LauncherApps.hasShortcutHostPermission()` 返回 false，或调用 `getShortcuts` 抛出 `SecurityException: Caller can't access shortcut information`
- **THEN** 应用跳过快捷方式扫描、不崩溃也不重试，改用内置已验证模板目录，并在管理页说明原因与提供「设为默认桌面以开启自动扫描」的可选入口

### Requirement: 内置条目支持 DEEPLINK 与 INTENT 直达参数模板
应用 SHALL 支持内置条目以 `DEEPLINK`（`ACTION_VIEW` + Uri）或 `INTENT`（显式 action + component + 字符串 extras + flags）两种模板直达目标页面，并 SHALL 为不可直达条目标注 `SHORTCUT_ONLY` 或 `MACRO_HINT`；每个模板 SHALL 附带真机验证信息（`verifiedOn` 版本、`verification.result` 与证据）。

#### Scenario: 微信扫一扫 INTENT 模板
- **WHEN** 用户启动内置条目「微信扫一扫」
- **THEN** 应用以 action `com.tencent.mm.ui.ShortCutDispatchAction`、component `com.tencent.mm/com.tencent.mm.ui.LauncherUI`、extra `LauncherUI.Shortcut.LaunchType=launch_type_scan_qrcode` 启动显式 Intent，进入微信扫一扫

#### Scenario: 支付宝付款码 DEEPLINK 模板
- **WHEN** 用户启动内置条目「支付宝付款码」
- **THEN** 应用以 `ACTION_VIEW` 启动 `alipays://platformapi/startapp?appId=20000056`，进入支付宝收付款页

#### Scenario: SHORTCUT_ONLY 条目
- **WHEN** 用户启动一个标注 `SHORTCUT_ONLY` 且当前不具备快捷方式宿主权限的条目（如云闪付扫一扫）
- **THEN** 应用不发起必然被拒绝的显式 Intent，提示该入口需用「自定义 + 录制宏」补齐

### Requirement: 关键词归类规则
分类器 SHALL 将快捷方式归类为 LEFT（扫一扫）、RIGHT（码）或 PENDING（待确认）：扫一扫类关键词（`扫一扫`、`扫码`、`扫描`、`scan`、`qr`）归 LEFT；码类关键词（`付款码`、`收付款`、`收款`、`支付码`、`乘车码`、`出行码`、`医保码`、`健康码`、`code`、`pay`、`ride`）归 RIGHT；同时命中时「扫」优先；匹配大小写不敏感。

#### Scenario: 双重命中
- **WHEN** 快捷方式标签同时包含「扫」与「付款」
- **THEN** 归入 LEFT 轮盘

#### Scenario: 大小写无关
- **WHEN** 快捷方式标签为「Scan QR」或「SCAN」
- **THEN** 归入 LEFT 轮盘

#### Scenario: 用户修改归类
- **WHEN** 用户把一条 PENDING 或 LEFT 条目在管理页改到 RIGHT
- **THEN** 该条目移动到右轮盘且该调整在后续扫描后保留

### Requirement: 条目管理与待确认
应用 SHALL 提供管理页展示全部条目（内置 / 扫描 / 宏 / 待确认），支持启用、禁用、删除（宏条目）、修改轮盘归类、排序以及将 PENDING 确认加入；对已卸载应用的条目 SHALL 保留状态标识。

#### Scenario: 确认待确认条目
- **WHEN** 用户点击待确认条目的「加入」并选择轮盘
- **THEN** 该条目从待确认移除并出现在所选轮盘

#### Scenario: 卸载应用
- **WHEN** 已提供快捷方式条目的应用被卸载
- **THEN** 其快捷方式条目被移除；对应内置条目转为不可用；用户创建的宏条目保留

### Requirement: 目录变动增量更新
应用 SHALL 在本机安装、更新、卸载带快捷方式的应用后增量刷新目录（监听 `LauncherApps.Callback` 或包变动广播，防抖 ≤ 1s），并 SHALL 在管理页提供手动刷新入口。

#### Scenario: 新安装应用
- **WHEN** 用户安装了一个带「扫一扫」快捷方式的 App
- **THEN** 该快捷方式在 1s 防抖后自动出现在左轮盘

#### Scenario: 手动刷新
- **WHEN** 用户点击管理页的「重新扫描」
- **THEN** 重新执行全量扫描并合并结果，展示新增 / 移除统计
