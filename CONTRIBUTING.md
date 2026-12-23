# 参与开发

按 [Windows 构建说明](README.md#windows-构建)完成基础验证。提交小范围的 Pull Request，说明场景、预期、实际结果和运行过的检查。界面修改附脱敏截图，解析、数值或刷新逻辑修改附可复现用例。

- 源码在 `app/src/main/java/com/example/grafana_native`。`data/remote` 负责实例接口，`domain` 负责模型和变量，`renderer` 处理面板，`ui` 管理界面与刷新。
- JVM 单测使用 `app/src/test`，固定样本在 `app/src/test/resources`。用模拟响应覆盖空数据、错误、超时、重试和过期请求。真实查询只经用户指定的 Grafana 服务发出。
- Android 测试使用 `app/src/androidTest`。优先使用独立的 API 31 模拟器。开发版包名为 `com.example.grafana_native`，Release 包名为 `app.metricdeck.android`。已有开发版实例的设备请覆盖安装两个 Debug APK，避免会在结束时卸载应用的测试任务。

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb install -r app/build/outputs/apk/debug/app-debug.apk
& $adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
& $adb shell am instrument -w com.example.grafana_native.test/androidx.test.runner.AndroidJUnitRunner
```

检查最终 `OK`、跳过项与异常。真实联调需要单独配置只读实例，`tools/dashboard_smoke.py` 的阶段 4、5 巡检依赖已导入的固定测试看板。报告中区分模拟响应、设备测试和真实数据对照。

请用合成数据复现问题。提交前检查文件清单，移除令牌、实例地址、业务标签、原始响应和个人路径。涉及凭据的问题请私下联系维护者。贡献代码沿用 [Apache-2.0](LICENSE)，引入素材或依赖需注明来源与许可。
