# 云端构建与模拟器安装

Android 编译由 [.github/workflows/android.yml](.github/workflows/android.yml) 在 GitHub Actions 上完成，本机不需要配置 Gradle。每次推送、Pull Request 或手动运行工作流时，都会分别构建两种 APK：

- `vrbilibili-x86_64-debug-apk` 适用于 MuMu x86_64 模拟器。
- `vrbilibili-arm64-v8a-debug-apk` 适用于 ARM64 手机。

## 下载 APK

1. 打开仓库的 **Actions** 页面。
2. 选择成功的 **Android APK** 运行记录。
3. 在 **Artifacts** 区域下载对应 ABI 的 APK。

APK 和 Cardboard AAR 都保留 7 天。两种 ABI 的任务并行运行，每个任务单独缓存并核验 Cardboard AAR。

## Cardboard 构建来源

工作流在 runner 的临时目录中浅克隆 [OpenNOW-VR](https://github.com/XYkadicloud/OpenNOW-VR)，固定在提交 `608d3803218e2a7dba6f6d691ea498e889d6381e`，并只复制 `third_party/cardboard` 到独立临时工程。AAR 按 `x86_64`、`arm64-v8a` 分别编译，构建结束后验证对应 ABI 的 `libcardboard_sdk_jni.so` 确实存在，再传给相同 ABI 的应用任务。

上游这个提交使用 AGP 9.2.0 与 Gradle 9.8.0。工作流在临时副本中做了可追溯的兼容覆盖，将 AGP 固定为 8.9.2、Gradle 固定为 8.11.1，以匹配应用工程；Cardboard 的 Android SDK 与 Java JNI bridge 仍从该固定提交构建。工作流还在临时副本中关闭了带单独 Unity Companion License 的 Unity 插件代码，避免将该组件装入应用。复制出来的 SDK 会保留上游许可证文件。

## 在 MuMu 中安装

先启动 MuMu。以下是本机 MuMu 15 的 ADB 路径与已使用过的连接地址，其他安装或实例请按实际地址调整。

```powershell
$adb = 'C:\Program Files\Netease\MuMuPlayer\nx_device\15.0\shell\adb.exe'
& $adb connect 127.0.0.1:16384
& $adb devices -l
```

设备状态显示为 `device` 后，解压云端 artifact，在 APK 所在目录执行安装。以下假定解压后的文件名为 `app-debug.apk`，若已重命名请替换文件名。

```powershell
$serial = '127.0.0.1:16384'
& $adb -s $serial install -r .\app-debug.apk
& $adb -s $serial shell am start -n dev.vrbili.spatial/dev.vrbili.MainActivity
```

0.3 预览版包名为 `dev.vrbili.spatial`。旧 `dev.vrbili.preview` 与 `dev.vrbili.debug` 会保留共存，不需要卸载或清空旧版数据。不同包名的登录状态、历史和收藏各自保存。

## 在手机上安装

从 Actions 下载 `vrbilibili-arm64-v8a-debug-apk`，解压后将 APK 传入 ARM64 Android 手机安装。设备可能要求为文件管理器允许“安装未知应用”。本项目最低支持 Android 7.0（API 24），Cardboard 头部转动体验需要陀螺仪。

## 手机存储

应用清单使用 `android:installLocation="preferExternal"`，请求系统优先在外部存储安装，实际位置取决于设备和系统策略。SD 卡卸载、物理拔出或切换到会卸载 SD 卡的 USB 大容量存储模式时，Android 会终止应用，卡重新挂载前应用不可使用。APK 按 ABI 分别构建，避免在手机包中携带模拟器原生库。

## 验证状态

本机 MuMu 曾通过 ADB 确认在线，ABI 为 `x86_64`、Android 15。0.2 的 ARM64 / x86_64 APK 和 Cardboard AAR 已在 GitHub Actions 构建成功，43 项 JVM 测试通过。0.2 已在 MuMu 验证应用启动、真实热门数据、本地视频播放和双眼影院显示。

0.3 空间版本轮等待 GitHub Actions 构建和 MuMu 复测。没有进行本地 Gradle 编译。真手机头显、真实手柄和全景片源尚未验证。B 站 CDN 曾返回 HTTP 403，评论仍有失败情况，不能将构建成功理解为完整 B 站业务功能已经可用。官方网页登录与本人 Cookie 认证流程也尚未完成真人验证。
