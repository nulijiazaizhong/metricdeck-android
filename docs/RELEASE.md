# 发布操作与验收

## 首次发布前

1. 根据 [Grafana Labs 商标政策](https://grafana.com/trademark-policy/)使用独立产品名称。确认仓库名、启动器名称、应用内标题和截图，按适用范围落实商标声明与授权。产品名为 MetricDeck，建议仓库名 `metricdeck-android`。发布前核查同名产品、商标和候选 Release 包名 `app.metricdeck.android`。Debug 包名及源码命名空间为 `com.example.grafana_native`，正式版启动组件为 `app.metricdeck.android/com.example.grafana_native.MainActivity`。包名决定安装身份，改变后需要重新配置实例。
2. 审核 `:app:dependencies --configuration releaseRuntimeClasspath` 及各依赖 POM。AndroidX（含 Compose、DataStore）、Kotlin、kotlinx、OkHttp、Okio、Guava listenablefuture、JetBrains annotations、JSpecify 采用 Apache-2.0，见 [许可证](../LICENSE)。分发时保留上游声明和适用的 NOTICE。离线地图由 Natural Earth 1:50m 经 world-atlas 2.0.2 生成，[ISC 许可和版权声明](../app/src/main/assets/world-atlas-LICENSE.txt)随 APK 提供。测试依赖仅用于测试。版本由 [版本目录](../gradle/libs.versions.toml)管理。
3. 在 [Android Studio 签名向导](https://developer.android.com/studio/publish/app-signing) 的 **Build → Generate Signed Bundle / APK → APK → Create new** 中创建专用发布密钥，保存在仓库外并离线备份。保存别名、密码和证书 SHA-256 指纹。后续更新使用相同密钥。签名文件和密码只由发布负责人管理。
4. GitHub 仓库 **Settings → Rules → Rulesets** 限制 `v*` 标签的创建、修改和删除，仅授权维护者可从已审核提交创建。保护主分支，要求 CI 成功。**Settings → Environments → production** 限定受保护的版本标签，设置必需审批人，禁止自审。没有审批保护时暂缓配置密钥。
5. 在 `production` 的 Environment secrets 保存 `KEYSTORE_BASE64`（密钥库的单行 Base64）、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`。Environment variables 配置 `RELEASE_APP_ID`、`RELEASE_CERT_SHA256`（64 位十六进制，去掉冒号）、`RELEASE_VERSION_CODE`（本次递增整数）。禁止把密钥交给普通 PR、日志或仓库文件。

## 每次发布

- 更新 `app/build.gradle.kts` 中的 `versionCode`、`versionName` 和变更记录。核对上个版本及环境变量。以新检出目录执行 [构建](../README.md#windows-构建)，核查目标版本实例、六类基础面板、时间和变量、断网恢复、手机和平板实测记录及截图。记录未完成项。
- [CI](../.github/workflows/ci.yml) 在分支和 PR 执行单测、两种构建和 Lint，并用运行器临时 Debug 证书签署 Release 副本，在 Android 12 检查启动后前台页面和进程。到 **Actions → Android CI → 对应运行 → Artifacts** 查看 `checks` 和 `unsigned-release`。未签名 APK 仅用于后续签名。
- `v0.1.0` 首发采用本地签名。对 CI 通过的同一提交构建 Release，用专用证书执行 `apksigner sign`，验证签名、版本、对齐和 Android 12 冷启动。对最终 APK 生成 SHA-256，在 GitHub Releases 选择对应标签，附上 `release.apk`、`SHA256SUMS` 和 `signature.txt`。保管好密钥库和密码，后续配置自动发布时沿用同一证书。
- 配置好受保护的自动发布环境后，从获准发布的提交创建与 `versionName` 一致的受保护标签，如版本 `0.2.0` 对应 `v0.2.0`。[发布工作流](../.github/workflows/release.yml) 重新运行 CI，审批人核对提交、版本、签名身份和发布范围后批准 `production`。签名步骤读取环境密钥，检查证书指纹。API 31 模拟器安装并验证前台 Activity 和进程，复核校验和后自动创建 GitHub Release。任何步骤失败先查看该步日志，禁止移动已发布标签。

## 安装前核验

在下载目录打开 PowerShell。文件校验和用于检查文件完整性，签名指纹须与维护者通过独立可信渠道公布的值一致。

```powershell
$expected = ((Get-Content .\SHA256SUMS -Raw) -split '\s+')[0]
if ((Get-FileHash .\release.apk -Algorithm SHA256).Hash -ne $expected) { throw 'APK 校验失败' }
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\apksigner.bat" verify --verbose --print-certs .\release.apk
if ($LASTEXITCODE -ne 0) { throw '签名无效' }
```

核对 `Signer #1 certificate SHA-256 digest`。安装后验证冷启动、已保存实例升级读取、看板加载和刷新。首发与升级分别记录。
