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

MuMu 自带的 ADB 常见路径如下，若安装目录不同，请按本机路径调整。

```powershell
$adb = 'C:\Program Files\Netease\MuMuPlayer\nx_device\15.0\shell\adb.exe'
& $adb devices -l
```

确认 MuMu 已启动，设备状态显示为 `device`，然后在 APK 所在目录安装。当前设备序列号是 `emulator-5554`，其他 MuMu 实例请使用 `adb devices -l` 显示的序列号。

```powershell
& $adb -s emulator-5554 install -r .\app-debug.apk
```

若要清理应用登录状态、历史、缓存和设置后再安装，当前 Debug 包名为 `dev.vrbili.debug`。

```powershell
& $adb -s emulator-5554 shell pm clear dev.vrbili.debug
& $adb -s emulator-5554 install .\app-debug.apk
```

`pm clear` 会删除该应用的本地数据，只在需要干净测试环境时执行。

## 手机存储

应用清单使用 `android:installLocation="preferExternal"`，系统会优先将应用安装到 SD 卡。SD 卡被拔出或切换到会卸载 SD 卡的 USB 大容量存储模式时，Android 会终止应用，卡重新挂载前应用不可使用。

## 验证状态

本机 MuMu 已通过自带 ADB 确认在线，报告 ABI 为 `x86_64`、Android 15。当前只完成工作流静态配置，没有本地编译。Cardboard AAR、两种 APK、手机安装和 MuMu 启动情况都需要等 GitHub Actions 运行及实际安装后才能验证。
