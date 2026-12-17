# 第三方组件声明

## Google Cardboard SDK

本应用使用 Google Cardboard SDK v1.36.0。SDK 使用 Apache License 2.0，构建版本固定在 [OpenNOW-VR 的 Cardboard 目录](https://github.com/XYkadicloud/OpenNOW-VR/tree/608d3803218e2a7dba6f6d691ea498e889d6381e/third_party/cardboard)，构建参数见 Actions 工作流。

## GPL-3.0 衍生部分

`VideoIds.kt` 移植自 PiliBabel / PiliPlus `lib/utils/id_utils.dart`，提交 `7d4b92a657d35dae2648810948bf2defd221f946`。本项目以 GNU GPL-3.0-only 发布，完整许可证见仓库根目录 `COPYING`，App 资源包 `licenses/GPL-3.0.txt`。

底栏、功能表面和按键流程参考 PiliBabel、BBLL、wiliwili 和 PiliPlayer。各仓库许可证范围不同，未宣称整个项目源自这些客户端代码。

## 代码来源

OpenNOW-VR r11（99f283c0d182abf8845ebed94d3300f79e5a1da5）提供了头部姿态、矩阵运算、GL 着色器编译、摇杆与按键归属逻辑，另有两组 JVM 测试。Theater 和 Headset 适配了其视图分层和窗口采样逻辑。MIT 许可见 assets/licenses/OpenNOW-VR.txt，Cardboard 的 Apache 2.0 许可见 assets/licenses/Cardboard.txt。
