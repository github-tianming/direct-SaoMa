# macro-automation

## ADDED Requirements

### Requirement: 自定义入口的创建与命名
应用 SHALL 允许用户创建自定义入口：输入名称（必填，1–20 字）、选择归属轮盘（左 / 右）与图标，然后进入宏录制；保存后该入口 SHALL 以 `MACRO` 类型加入所选轮盘。

#### Scenario: 创建自定义入口
- **WHEN** 用户点击「新建自定义」，输入名称「麦当劳点餐码」、选择右轮盘、完成录制并保存
- **THEN** 「麦当劳点餐码」出现在右轮盘，启动它时执行对应宏

#### Scenario: 名称为空
- **WHEN** 用户未填写名称就点保存
- **THEN** 提示名称必填并阻止保存

#### Scenario: 取消创建
- **WHEN** 用户在录制中取消
- **THEN** 不生成入口与宏，返回创建页

### Requirement: 宏录制（无障碍采集）
应用 SHALL 在用户显式开启录制后，通过无障碍服务采集操作步骤，至少支持：点击（节点标识）、滚动、页面切换等待、等待时长；录制期间 SHALL 显示可停止 / 取消的悬浮控制条；SHALL NOT 记录密码 / 验证码类输入框内容。

#### Scenario: 录制点击步骤
- **WHEN** 录制中用户在目标 App 点击一个可点击控件
- **THEN** 记录一个 TapNode 步骤，包含 viewId、text / contentDescription、className 与 bounds

#### Scenario: 录制页面等待
- **WHEN** 录制中目标 App 切换到新窗口
- **THEN** 记录一个页面锚点等待步骤，供回放时等待页面出现

#### Scenario: 密码框保护
- **WHEN** 录制中焦点落在 `isPassword=true` 的输入框或验证码输入控件
- **THEN** 不记录其文本内容

#### Scenario: 停止或取消录制
- **WHEN** 用户点击悬浮控制条的「结束」或「取消」
- **THEN** 前者生成步骤预览供保存，后者丢弃本次录制且不落库

### Requirement: 宏步骤可编辑
应用 SHALL 提供宏步骤预览与编辑：可删除步骤、调整等待时间、插入等待 / 启动应用 / 返回步骤，并可预览步骤数量与顺序。

#### Scenario: 删除录制步骤
- **WHEN** 用户在步骤预览中删除中间某个 TapNode 步骤
- **THEN** 保存后的宏不再执行该步骤

### Requirement: 宏回放（无障碍执行）
应用 SHALL 通过无障碍服务回放宏：节点步骤优先 `AccessibilityNodeInfo.ACTION_CLICK`（节点不可点击时上溯最近可点击父节点，再不行用节点 bounds 中心坐标点击），坐标 / 滑动步骤使用 `dispatchGesture`，每步 SHALL 在超时（默认 5s）内轮询等待目标节点出现；任一步失败 SHALL 终止回放并提示失败步骤；回放期间 SHALL 支持中断。

#### Scenario: 回放成功
- **WHEN** 用户启动一个已录制的宏且无障碍服务已启用
- **THEN** 应用退到后台，宏按步骤顺序执行并到达目标页面

#### Scenario: 节点等待超时
- **WHEN** 某一步在 5s 内未找到目标节点
- **THEN** 回放立即终止，通过通知 / 悬浮条提示失败步骤，不重试循环

#### Scenario: 用户中断回放
- **WHEN** 回放中用户点击「停止」或按音量下键
- **THEN** 当前回放立即停止

#### Scenario: 无障碍未开启
- **WHEN** 用户尝试录制或回放但无障碍服务未启用
- **THEN** 跳转系统无障碍设置页并高亮本服务，返回后自动刷新状态

### Requirement: 宏数据本地存储与隐私
宏 SHALL 仅存储在设备本地，SHALL NOT 上传网络；删除宏条目时 SHALL 同时删除对应宏数据；录制与回放 SHALL 仅在用户显式触发时进行。

#### Scenario: 删除宏条目
- **WHEN** 用户在管理页删除一个宏条目
- **THEN** 该条目与其 Macro 数据都被删除，不可再回放

#### Scenario: 不发起网络上传
- **WHEN** 应用执行录制、回放或保存宏
- **THEN** 不发起任何网络请求
