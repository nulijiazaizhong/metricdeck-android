# MetricDeck

Android 原生看板客户端

面向自建 Grafana® OSS 实例的独立、非官方只读客户端。用 Kotlin 和 Jetpack Compose 在手机和平板上绘制看板。支持 Android 12.0 及以上版本。

![固定测试看板的浅色和深色界面](docs/images/dashboard.png)

Android 12 模拟器实拍，使用固定变量测试看板，已裁去实例信息。实体设备截图待补。

## 使用

需要 Android 12.0（API 31）或更高版本。开发者可按下文构建安装。从 [GitHub Releases](https://github.com/nulijiazaizhong/metricdeck-android/releases/latest) 下载 `release.apk`、`SHA256SUMS` 和 `signature.txt`，按[发布说明](docs/RELEASE.md)核验来源和签名，再在手机文件管理器中打开 APK 安装。

1. 在 Grafana 管理界面创建专用 Service Account，从 Viewer 角色开始。仅授予目标组织、文件夹和看板的读取权限，以及所需数据源的读取、查询权限。按需设置令牌有效期。精确的最小权限组合仍需按部署验证。
2. 在应用里点「添加实例」，输入名称、HTTPS 实例根地址（保留反向代理子路径）和令牌，点「测试并保存」。令牌由 Android Keystore 保护的密钥加密后保存在本机。只在应用中输入令牌。
3. 选择实例和看板。可切换时间范围、调整变量、手动或定时刷新、收藏看板、展开面板详情。外观支持浅色、深色和跟随系统。

## 兼容范围

| 功能 | 已实现的路径和边界 |
| --- | --- |
| 服务器 | 目标 OSS 13.1.3 待实测，13.4.1 已实测。认证与版本使用 `/api/user`、`/api/frontend/settings` |
| 看板 | `/apis/dashboard.grafana.app/v1/namespaces/{namespace}/dashboards` 及按 UID 读取。旧接口使用 `/api/search` 与 `/api/dashboards/uid/{uid}` |
| 数据 | `/api/datasources`、`POST /api/ds/query`，经 `/api/datasources/proxy/uid/{uid}/…` 读取标签或序列。支持 Prometheus 和部分 Loki 场景 |
| 面板 | Stat、Time series、Gauge、Table、Bar chart、Pie chart、Logs、State timeline、Geomap。地图使用离线底图，支持坐标点和保存的视图 |
| 变量 | Constant、Custom、Text box、Query，支持多选、All 与级联。`$__rate_interval` 按 15 秒抓取间隔估算 |
| 布局与处理 | 行折叠、自适应列、部分字段覆盖和表格转换，如合并、排序、字段组织。第三方插件、自定义转换和复杂图层可能无法还原 |

## Windows 构建

安装 [JDK 21](https://adoptium.net/temurin/releases/?version=21) 和 [Android Studio](https://developer.android.com/studio)。打开工程，在 **Tools → SDK Manager** 安装 Android SDK Platform 37.0、Build Tools 36.0.0、Platform Tools。Sync 后在工程根目录打开 PowerShell，确认 `java -version` 显示 21。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:lintRelease :app:assembleDebug :app:assembleRelease
```

看到 `BUILD SUCCESSFUL` 后，在 **Tools → Device Manager** 启动 API 31 模拟器，再执行以下命令。自定义 SDK 路径时替换 `$sdk`。

```powershell
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
& "$sdk\platform-tools\adb.exe" devices
& "$sdk\platform-tools\adb.exe" install -r .\app\build\outputs\apk\debug\app-debug.apk
```

设备状态应为 `device`，安装成功显示 `Success`。从应用列表打开。开发版沿用 `com.example.grafana_native`，Release 使用 `app.metricdeck.android`。两个版本可以同时安装，首次使用正式版时需要单独添加实例。默认 Release 产物 `app/build/outputs/apk/release/app-release-unsigned.apk` 需要签名后安装。

## 常见问题

- **构建找不到 SDK**　检查 SDK Manager 中的路径和本机 `local.properties` 的 `sdk.dir`。
- **连接失败**　先检查设备网络、证书链和 HTTPS 根地址。遇到重定向请填写最终地址。401 检查令牌有效期，403 检查组织、文件夹、看板及数据源权限。
- **看板为空或数值不同**　先对齐时间窗口、时区、变量和抓取间隔，再核对面板详情中的查询状态。单个查询失败时可重试。
- **安装签名冲突**　检查已装版本的签名和包名。使用同签名更新，或在单独的模拟器验证。卸载会删除本地实例。

[贡献指南](CONTRIBUTING.md) · [变更记录](CHANGELOG.md) · [发布与第三方许可](docs/RELEASE.md) · [Apache-2.0](LICENSE)

[Grafana Labs 商标政策](https://grafana.com/trademark-policy/)适用于相关名称。MetricDeck 是独立项目，与 Grafana Labs 无隶属、赞助或背书关系。
