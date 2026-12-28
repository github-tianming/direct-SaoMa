# brand-logo

## ADDED Requirements

### Requirement: 「扫！码！」艺术字品牌标识
应用 SHALL 拥有以中文艺术字「扫！码！」为核心的品牌 logo：超粗体字形、字距收紧、整体轻微前倾，两个感叹号为强调色；并 SHALL 提供矢量源文件 `art/logo.svg` 与位图 `art/logo-512.png`。

#### Scenario: 矢量源与位图交付
- **WHEN** 检查项目仓库 `art/` 目录
- **THEN** 存在 `logo.svg` 与 `logo-512.png`，内容为「扫！码！」艺术字

#### Scenario: 启动页展示
- **WHEN** 应用启动
- **THEN** 启动页（Splash）显示「扫！码！」logo，与桌面图标一致

#### Scenario: 关于页展示
- **WHEN** 用户打开关于页
- **THEN** 显示应用名「扫！码！」与 logo

### Requirement: 自适应启动图标
应用 SHALL 提供自适应图标（前景 + 背景）并在桌面显示；SHALL 提供 Android 13+ 主题图标（monochrome）与单色通知小图标；图标在 48dp 尺寸下 SHALL 仍可辨认「扫码」二字。

#### Scenario: 桌面图标
- **WHEN** 应用安装到设备
- **THEN** 桌面显示的图标为「扫！码！」艺术字，应用名为「扫！码！」

#### Scenario: 主题图标
- **WHEN** 用户在 Android 13+ 开启主题图标
- **THEN** 应用图标使用单色 monochrome 版本并保持可辨

#### Scenario: 圆形遮罩
- **WHEN** 桌面使用圆形图标遮罩
- **THEN** 「扫！码！」主体文字不被裁切

### Requirement: 应用身份标识
应用 SHALL 使用应用名「扫！码！」、applicationId `com.saoma.quickwheel`，并 SHALL 在设置 / 关于中显示版本号。

#### Scenario: 安装后名称
- **WHEN** 用户安装 APK
- **THEN** 系统应用列表中显示名称为「扫！码！」
