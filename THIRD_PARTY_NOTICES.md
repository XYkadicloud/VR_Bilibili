# 第三方组件声明

## PiliBabel 手机客户端源码

`client/` 包含完整的 [PiliBabel](https://github.com/SiqYin/PiliBabel) 源码，固定于提交 `7d4b92a657d35dae2648810948bf2defd221f946`。该代码以 GNU GPL-3.0 发布，原始许可证保留在 `client/LICENSE`，上游说明与修改记录见 `client/STATEMENT.md` 和 `client/UPSTREAM-SYNC.md`。源码继承 PiliNara / PiliPlus，保留了其页面、HTTP/gRPC 客户端、账号流程、模型和播放器。

本项目在该源码上增加 Cardboard 空间窗口、Android 宿主与手柄输入适配。请以 `client/LICENSE` 和各文件头部的原始许可为准分发，并在公开发行时一并提供对应完整源代码与修改说明。

## Google Cardboard SDK

本应用使用 Google Cardboard SDK v1.36.0。SDK 使用 Apache License 2.0，构建版本固定在 [OpenNOW-VR 的 Cardboard 目录](https://github.com/XYkadicloud/OpenNOW-VR/tree/608d3803218e2a7dba6f6d691ea498e889d6381e/third_party/cardboard)，构建参数见 Actions 工作流。

## GPL-3.0 衍生部分

以下部分来自 [PiliBabel](https://github.com/SiqYin/PiliBabel) / PiliPlus，固定参考提交为 `7d4b92a657d35dae2648810948bf2defd221f946`。

- `VideoIds.kt` 移植 `lib/utils/id_utils.dart` 中的 BV / AV 转换和视频标识解析逻辑。
- `ui/PhoneBrowse.kt` 适配 `lib/pages/rcmd/view.dart` 的推荐网格、加载状态组织，以及 `lib/common/widgets/floating_navigation_bar.dart` 的浮动导航结构和尺寸规则。Dart / Flutter 组件已按本项目现有 Compose 状态与回调适配。
- 官方网页登录页面路由参考 `lib/pages/login/web_login_view.dart`。账号凭据由官方页面处理。

本项目以 GNU GPL-3.0-only 发布，完整许可证见仓库根目录 [COPYING](COPYING)，App 资源包 `licenses/GPL-3.0.txt`。适配文件保留来源说明。上游浮动导航文件另有 Flutter Authors 版权和 BSD 许可标注，可查阅原文件及 [Flutter LICENSE](https://github.com/flutter/flutter/blob/master/LICENSE)。本项目手机页面借鉴其组件组织与尺寸规则，未打包 Flutter 引擎或原始 Dart 组件。

功能表面和按键流程也参考了 [BBLL](https://github.com/xiaye13579/BBLL)、[wiliwili](https://github.com/xfangfang/wiliwili) 和 [PiliPlayer](https://github.com/OrientCOMPASS/piliplayer)。BBLL 提供的公开仓库没有可复用应用源码。本项目未打包上述三个项目的完整应用或播放器。

## 代码来源

OpenNOW-VR r11（99f283c0d182abf8845ebed94d3300f79e5a1da5）提供了头部姿态、矩阵运算、GL 着色器编译、摇杆与按键归属逻辑，另有两组 JVM 测试。Theater 和 Headset 适配了其视图分层和窗口采样逻辑。MIT 许可见 assets/licenses/OpenNOW-VR.txt，Cardboard 的 Apache 2.0 许可见 assets/licenses/Cardboard.txt。

## Cinema Hall 影院全景

`app/src/main/assets/scenes/cinema.webp` 取自 Poly Haven 的 [Cinema Hall](https://polyhaven.com/a/cinema_hall)，作者为 Sergej Majboroda，采用 [CC0 1.0 Universal](https://creativecommons.org/publicdomain/zero/1.0/) 公有领域贡献声明。发行方许可说明见 [Poly Haven License](https://polyhaven.com/license)。

本项目将官方 8192×4096 tone-mapped JPEG 缩放为 2048×1024，水平旋转使幕布朝向正前方，调整亮度和色彩，并将原照片幕布中的影片画面处理为暗幕，最后压缩为 WebP。原图校验、下载地址和加工细节保存在 `app/src/main/assets/scenes/credits.txt`。素材压缩后约 194 KiB，不需要额外运行时依赖。
