# 手动 Android CI 基线

## 用途

`.github/workflows/pilibabel.yml` 只响应 `workflow_dispatch`。手动启动后先按 ABI 构建或恢复 Cardboard SDK AAR，再并行构建两份 PiliBabel 客户端 Debug APK：

- `full-client-base-arm64-v8a`，供 ARM64 手机使用。
- `full-client-base-x86_64`，供 MuMu x86_64 模拟器试装。

每个 APK 和 Cardboard AAR 都只带对应 ABI，Actions artifact 保存 7 天。工作流目前只定义了这些步骤，尚未手动触发，不能声称 APK 或 AAR 已由 CI 产出。源码包含 Cardboard 双眼空间窗口与注视输入宿主，PixelCopy 只捕获 Flutter `SurfaceView` 供 UI atlas 使用。media-kit 独立视频 Surface 桥源码已经加入，播放器调用点和 Surface 交接仍待构建验证。180°/360° 投影及 SBS/TB 分眼播放仍未用真实片源接通验证。

## Cardboard SDK AAR

`cardboard` job 使用 OpenNOW-VR 固定提交 `608d3803218e2a7dba6f6d691ea498e889d6381e` 中的 `third_party/cardboard`，分别构建 `arm64-v8a` 和 `x86_64` AAR。构建步骤复用根目录旧工作流的 Gradle/AGP/Protobuf/CMake 兼容补丁，并禁用单独授权的 Unity 插件，只保留 Cardboard Android SDK 与 JNI。

每个 AAR 会检查 `CardboardView` 类以及当前 ABI 的 `libcardboard_sdk_jni.so`、`libGfxPluginCardboard.so`，并拒绝其他 ABI。`android-debug` job 依赖 Cardboard job，下载同 ABI 的 `sdk-debug.aar` 到 `client/android/app/libs/`，再重命名为 Gradle 声明的 `cardboard-sdk.aar`。

## 复用的构建步骤

完整客户端 job 计划检出完整 Git 历史，安装 JDK 17、Android API 37 与 Flutter 3.47.2，然后调用上游：

1. `client/lib/scripts/patch.ps1 -platform android`，给 Flutter SDK 和 `material_ui` 应用 PiliBabel 所需补丁。
2. `client/lib/scripts/build.ps1 android`，根据 Git 历史生成版本信息和 `pili_release.json`。
3. `flutter build apk --debug --dart-define-from-file=pili_release.json --pub`。

`patch.ps1` 会重置 `$env:FLUTTER_ROOT` 下 Flutter SDK 的 Git 工作树，所以工作流明确计算 SDK 根目录，并关闭 Flutter action 的缓存。脚本也把 `$env:GITHUB_WORKSPACE` 改为 `client/`，因为补丁脚本会从该变量拼接补丁路径。它把 Pub 缓存路径写死为 `~/.pub-cache`，因此工作流沿用 Flutter 的默认缓存目录。

`client/android/app/build.gradle.kts` 使用 `vrbiliAbi` Gradle 属性限定单一 ABI。CI 通过 `ORG_GRADLE_PROJECT_vrbiliAbi` 传入矩阵值，默认值为 `arm64-v8a`。Cardboard AAR job 当前固定 NDK 29.0.14206865 和 CMake 3.31.6，客户端 Gradle 使用 Flutter 声明的 NDK 版本。SDK Manager 接受许可后由 Android Gradle Plugin 解析所需组件，实际解析结果未验证。

## 包名与安装位置

基础 applicationId 是 `dev.vrbili.client`，Debug 构建保留上游 `.debug` 后缀，最终包名为 `dev.vrbili.client.debug`。Gradle namespace `com.example.pilinara` 保持不变，供上游 Android 类引用。

Manifest 设为 `android:installLocation="preferExternal"`。Android 系统按设备存储状态决定实际安装位置。若应用安装到 SD 卡，SD 卡卸载、物理拔出或 USB 大容量存储使其不可用时，系统会终止应用且应用暂时无法启动；后台音频服务也会停止。

## 和现有工作流的关系

根目录已有 `.github/workflows/android.yml`，负责在根目录 `app/` 构建独立 Android 工程与 OpenNOW Cardboard AAR，并带有 push、pull request 触发条件。本次没有修改它，以免改变已有 Cardboard AAR 流程。新增的 PiliBabel 工作流没有 push 或 pull request 触发器。

## 验证状态

工作流、AAR 下载路径和 Gradle 依赖已静态核对，尚未执行任何编译，也没有手动触发 GitHub Actions。托管 runner 是否能完成 Cardboard AAR、Flutter APK、API 37 与 NDK 解析，仍需之后手动运行此工作流验证。AAR 检查会验证 Cardboard 类和 ABI 原生库，APK 检查会验证 ZIP 完整并确认所有 `.so` 只属于目标 ABI。

原生注视点击曾尝试使用 `AccessibilityNodeInfo.performAction`，该方式没有可靠的 Flutter 框架无障碍连接。当前宿主改为将命中位置换算为 Flutter 本地坐标后合成 `MotionEvent`，这条链路尚未编译或在 MuMu、真机运行验证。
