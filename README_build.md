# 云端构建与安装

完整 PiliBabel 客户端由 [PiliBabel Cardboard 工作流](https://github.com/XYkadicloud/VR_Bilibili/actions/workflows/pilibabel.yml) 在 GitHub Actions 构建。开发分支有新提交时会自动构建，也可以在 Actions 页面手动运行。

工作流为手机生成 ARM64 release APK，为 MuMu 生成 x86_64 debug APK。两个任务各自打包对应 ABI 的 Cardboard 原生库，避免把模拟器库装进手机 APK。

| 设备 | Actions artifact | 应用包名 |
| --- | --- | --- |
| ARM64 手机 | `vrbili-arm64-v8a-release-apk` | `dev.vrbili.client` |
| MuMu x86_64 | `vrbili-x86_64-debug-apk` | `dev.vrbili.client.debug` |

APK 和 AAR artifact 保留 7 天。选择成功的工作流记录，在页面底部的 **Artifacts** 下载对应包。

仓库根目录的 `app/` 是一套独立的 Compose 空间客户端，由 [Android 工作流](https://github.com/XYkadicloud/VR_Bilibili/actions/workflows/android.yml) 构建，包名为 `dev.vrbili.spatial`。上表的完整客户端 APK 来自 `client/` Flutter 工程。

## Cardboard 构建来源

工作流在 runner 临时目录浅克隆 [OpenNOW-VR](https://github.com/XYkadicloud/OpenNOW-VR)，固定在提交 `608d3803218e2a7dba6f6d691ea498e889d6381e`，只复制 `third_party/cardboard` 到独立工程。Cardboard AAR 按 `x86_64` 和 `arm64-v8a` 分开构建，并核验 Java 类与 JNI 原生库的 ABI。

该 OpenNOW-VR 提交使用 AGP 9.2.0 与 Gradle 9.8.0。工作流在 runner 临时副本中使用 AGP 8.9.2、Gradle 8.11.1、Protobuf 插件 0.9.4 和 CMake 3.31.6。带单独 Unity Companion License 的 Unity 插件不进入应用，Cardboard Android SDK 和 JNI bridge 会保留。

## 在 MuMu 安装

先启动 MuMu，再连接其 ADB 端口。MuMu 15 的常见 ADB 路径与本项目使用过的端口如下。

```powershell
$adb = 'C:\Program Files\Netease\MuMuPlayer\nx_device\15.0\shell\adb.exe'
& $adb connect 127.0.0.1:16384
& $adb devices -l
```

设备状态显示为 `device` 后，解压 `vrbili-x86_64-debug-apk`，在 APK 所在目录执行安装和启动。

```powershell
$serial = '127.0.0.1:16384'
& $adb -s $serial install -r .\vrbili-x86_64-debug.apk
& $adb -s $serial shell monkey -p dev.vrbili.client.debug 1
```

如果端口拒绝连接，请在 MuMu 的实例设置中确认当前 ADB 地址和端口。2026-12-20 本机的 ADB 列表为空，`127.0.0.1:16384` 连接被拒绝，因此这次没有安装或复测 APK。

## 在手机安装

下载 `vrbili-arm64-v8a-release-apk`，解压后安装 `vrbili-arm64-v8a-release.apk`。Android 可能要求文件管理器允许“安装未知应用”。最低支持 Android 7.0（API 24），Cardboard 头部追踪需要陀螺仪。

release APK 在工作流没有 `client/android/key.properties` 时使用 runner 的默认 debug 签名配置。更换 runner 签名密钥后，Android 可能要求先卸载旧包再安装新包。卸载会删除该应用的本机历史、收藏和登录数据。

## 存储与验证

应用清单设置 `android:installLocation="preferExternal"`，请求系统优先安装到外部存储，最终位置由 Android 决定。SD 卡卸载、拔出，或切换到会卸载 SD 卡的 USB 大容量存储模式时，系统会终止应用，重新挂载前无法使用。

本项目不在本机执行 Gradle 或 Flutter 构建。Actions run `50592272653` 的 ARM64 release、x86_64 debug 和两个 Cardboard AAR job 均成功。ARM64 release artifact ZIP 为 50,193,930 字节，上一轮 ARM64 debug artifact ZIP 为 128,144,901 字节，压缩包体积约少 61%。artifact API 提供的是 ZIP 大小，精确 APK 文件大小未从公开 job 日志取得。

当前模拟器 ADB 不可达，在线播放、登录、评论、真实片源的 VR 投影、手柄与头显体验仍需在可连接的 MuMu 和手机上验证。B 站 CDN 曾对播放地址返回 HTTP 403，应用不伪造客户端身份或请求头绕过服务限制。
