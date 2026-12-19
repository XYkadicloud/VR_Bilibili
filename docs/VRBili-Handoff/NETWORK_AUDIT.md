# 网络身份与请求头审计

审计日期为 2026-12-18。本文记录本次三个指定文件的改动和仍未检查的上游网络身份代码，不能作为全仓身份审计已完成的证明。

## 本次修改

- `client/lib/http/init.dart` 保留 `Request.buvidActive(Account)` 的调用签名，但不再生成随机设备负载或调用 `activateBuvidApi`。412、429、5xx 等原有有限重试继续运行，不再通过重试刷新模拟指纹。Dio 默认请求头使用当前应用标识 `PiliBabel`。
- `client/lib/pages/login/web_login_view.dart` 删除固定桌面 UA 和覆盖 `Navigator` 的脚本。登录页继续使用系统 WebView 默认身份，保留官方 H5 登录地址、Cookie 导入、登录状态检测和外部应用跳转。
- `client/lib/plugin/pl_player/controller.dart` 的播放和 Range 线路预检统一使用当前应用标识 `PiliBabel`，不再附加 B 站网页 Referer 或按令牌切换浏览器、官方客户端身份。URL、服务端签发的播放令牌、线路选择和 1 字节 Range 预检保持原样。
- Cookie、CSRF、WBI 签名、accessKey、账号和 API 参数逻辑没有在这三个文件中改动。

`buvidActive` 仍会被上游账号管理器调用，但函数立即返回，也不改写账号的 `activated` 状态，因此账号刷新时可能重复调用这个本地空操作，不会发出设备激活请求。

## 尚未处理的上游路径

以下代码在本次允许修改范围之外，仍需单独审查。部分逻辑会生成或请求设备标识，部分会覆盖请求 UA 或 Referer。本次没有逐一确认它们的用途和服务端要求。

- `client/lib/utils/accounts/account.dart` 的登录和匿名 Cookie Jar 构造会调用 `setBuvid3()`。匿名账号删除后会请求 `/x/frontend/finger/spi`，失败时回退到随机生成的 `buvid3`。该文件中的代码仍然存在。
- `client/lib/utils/accounts/grpc_headers.dart` 仍设置 `Constants.userAgent`。
- `client/lib/utils/accounts/account_manager/account_mgr.dart` 仍会为未显式带 Referer 的普通请求补上 `HttpString.baseUrl`。因此 Dio 默认头的调整不代表所有实际请求都不带 Referer。
- HTTP 封装 `client/lib/http/video.dart`、`download.dart`、`login.dart`、`live.dart`、`member.dart` 和 `fav.dart` 仍有 UA 或 Referer 覆盖。
- 登录验证 `client/lib/pages/login/geetest/geetest_webview_dialog.dart` 仍指定 `BrowserUa.mob`。
- 音频、下载和 WebView 路径 `client/lib/pages/audio/controller.dart`、`client/lib/services/download/local_download_service.dart`、`client/lib/pages/webview/view.dart` 仍按代码路径设置 UA 或 Referer。
- 播放器图像转换 `client/lib/plugin/pl_player/widgets/mpv_convert_webp.dart` 仍设置浏览器 UA 和 Referer。

因此，这次只移除了三个入口里的桌面登录指纹、播放器浏览器指纹和设备激活请求。全仓仍有未审查的身份相关代码，发布说明不应声称整个应用已经消除了模拟身份。

## 影响与验证状态

服务端可能拒绝 `PiliBabel` UA 下的部分网页登录或媒体请求，返回 403、412、429 或其他错误。客户端会显示实际请求结果，不会退回到伪造浏览器或官方客户端身份。若出现限制，应通过官方开放接口、官方 SDK 或服务端允许的认证方式解决。

已对三个目标文件做静态文本扫描，确认不再引用 `BrowserUa`、`Constants.userAgent`、`HttpString.baseUrl`、`activateBuvidApi` 或桌面 `Navigator` 注入脚本。没有运行 Flutter/Dart 编译或测试，没有发出网络请求，没有在登录账号或 MuMu 模拟器上验证。编译应由 GitHub Actions 执行，真机服务端兼容性仍未验证。

修改前备份如下：

- `client/lib/http/init.dart.20261218-121904.bak`
- `client/lib/pages/login/web_login_view.dart.20261218-121904.bak`
- `client/lib/plugin/pl_player/controller.dart.20261218-121904.bak`
