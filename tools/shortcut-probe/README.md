# shortcut-probe（任务 2.4 真机验证工具）

用于在真机上验证「扫！码！」catalog 的直达参数与快捷方式行为的最小探测 APK（仅验证用，不属于正式应用）。

## 命令（结果写入 logcat，tag = `SaomaProbe`）

```powershell
$adb = 'F:\ai-touching-toolchains\android-sdk\platform-tools\adb.exe'
& $adb shell am start -n com.saoma.probe/.ProbeActivity --es cmd list          # 读取三款 App 长按快捷方式（需自身为默认桌面，否则 SecurityException）
& $adb shell am start -n com.saoma.probe/.ProbeActivity --es cmd wechat_scan   # 微信扫一扫：显式 Intent + LaunchType=launch_type_scan_qrcode
& $adb shell am start -n com.saoma.probe/.ProbeActivity --es cmd wechat_pay    # 微信收付款：显式 Intent + LaunchType=launch_type_offline_wallet
& $adb shell am start -n com.saoma.probe/.ProbeActivity --es cmd up_scan       # 云闪付扫一扫：验证 UPActivity3DTouch 未导出（SecurityException）
& $adb shell am start -n com.saoma.probe/.ProbeActivity --es cmd up_pay
& $adb shell am start -n com.saoma.probe/.ProbeActivity --es cmd up_ride
& $adb shell am start -n com.saoma.probe/.ProbeActivity --es cmd uri --es uri "alipays://platformapi/startapp?appId=20000056"   # ACTION_VIEW 启动 URI
& $adb shell am start -n com.saoma.probe/.ProbeActivity --es cmd start_shortcut --es pkg com.tencent.mm --es id launch_type_scan_qrcode
& $adb logcat -d -s SaomaProbe
```

## 构建（本机工具链）

```powershell
$env:JAVA_HOME = 'F:\ai-touching-toolchains\jdk-17'
$env:GRADLE_USER_HOME = 'F:\ai-touching-toolchains\gradle-home'
& 'F:\ai-touching-toolchains\gradle-8.11.1\bin\gradle.bat' -p tools\shortcut-probe assembleDebug --no-daemon
& $adb install -r tools\shortcut-probe\app\build\outputs\apk\debug\app-debug.apk
```

验证结论与完整数据见 [docs/verify/task-2.4-device-verification.md](../../docs/verify/task-2.4-device-verification.md)。
