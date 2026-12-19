import 'dart:async';
import 'dart:convert' show utf8;
import 'dart:io';

import 'package:PiliPlus/http/constants.dart';
import 'package:PiliPlus/http/loading_state.dart';
import 'package:PiliPlus/http/retry_interceptor.dart';
import 'package:PiliPlus/http/user.dart';
import 'package:PiliPlus/utils/accounts.dart';
import 'package:PiliPlus/utils/accounts/account.dart';
import 'package:PiliPlus/utils/accounts/account_manager/account_mgr.dart';
import 'package:PiliPlus/utils/cdn_region.dart';
import 'package:PiliPlus/utils/cdn_speed_test.dart';
import 'package:PiliPlus/utils/dns_proxy.dart';
import 'package:PiliPlus/utils/dns_resolver.dart';
import 'package:PiliPlus/utils/feed_cold_start.dart';
import 'package:PiliPlus/http/host_limiter.dart';
import 'package:PiliPlus/utils/host_health.dart';
import 'package:PiliPlus/utils/net_status.dart';
import 'package:PiliPlus/utils/global_data.dart';
import 'package:PiliPlus/utils/login_utils.dart';
import 'package:PiliPlus/utils/storage_pref.dart';
import 'package:brotli/brotli.dart';
import 'package:connectivity_plus/connectivity_plus.dart';
import 'package:dio/dio.dart';
import 'package:dio/io.dart';
import 'package:dio_http2_adapter/dio_http2_adapter.dart';
import 'package:flutter/foundation.dart' show kDebugMode, listEquals;

class Request {
  static const _userAgent = 'PiliBabel';
  static final gzip = ZLibDecoder(gzip: true);
  static const brotli = BrotliDecoder();

  static final Request _instance = Request._internal();
  static late AccountManager accountManager;
  static final _enableHttp2 = Pref.enableHttp2;
  static late final Dio dio;
  static Dio? _http11Dio;
  static Dio get http11Dio =>
      _http11Dio ??= _enableHttp2 ? _cloneHttp11Dio() : dio;
  factory Request() => _instance;

  /// 设置cookie
  static void setCookie() {
    accountManager = AccountManager();
    dio.interceptors.add(accountManager);
    Accounts.refresh();
    LoginUtils.setWebCookie();

    if (Accounts.main.isLogin) {
      final coin = Pref.userInfoCache?.money;
      if (coin == null) {
        setCoin();
      } else {
        GlobalData().coins = coin;
      }
    }
  }

  static Future<void> setCoin() async {
    final res = await UserHttp.getCoin();
    if (res case Success(:final response)) {
      GlobalData().coins = response;
    }
  }

  /// 启动预热：提前对两个主域名各建一条连接（完成 DNS + TCP + TLS，HTTP/2 下
  /// 后续所有请求直接复用）。官方 APP 启动即建长连接，海外高 RTT 下这能省掉
  /// 首屏每路请求 2~3 个 RTT 的握手成本。响应内容无所谓（404 也可以），
  /// 要的只是连接进池。延迟 1.5 秒避开启动峰值，失败静默。
  static Future<void> prewarm() async {
    // B4.2 首页冷启动首屏：与官方一样在启动阶段先把首屏 feed 取回来（账号就绪
    // 后才发），用户点开首页直接命中。失败静默，不影响任何正常加载。
    FeedColdStart.warm();
    await Future.delayed(const Duration(milliseconds: 1500));
    // 顺手把解析也预热掉：结果进缓存后，后面的请求不用再等解析。
    // 直连模式（Pref.netDirect）下请求不经自解析代理，解析缓存用不上，跳过即可，
    // 免得在启动时白跑一次 DoH/解析。
    if (!Pref.netDirect) {
      DnsResolver.warm(const [
        'api.bilibili.com',
        'app.bilibili.com',
        'grpc.biliapi.net',
        'i0.hdslb.com',
      ]);
    }
    for (final host in const [
      HttpString.apiBaseUrl,
      HttpString.appBaseUrl,
      // gRPC 原生主机也建一条：官方启动即与 gRPC 主机建长连接
      HttpString.grpcBaseUrl,
    ]) {
      try {
        await Request()
            .get(
              '$host/',
              options: Options(
                validateStatus: (_) => true,
              ),
            )
            .timeout(const Duration(seconds: 8));
      } catch (_) {}
    }
  }

  /// 保留上游调用签名。此版本不向 B 站提交模拟设备指纹或激活请求。
  static Future<void> buvidActive(Account _) async {}

  static Dio _cloneHttp11Dio() {
    final h11 = dio.clone(
      httpClientAdapter:
          (dio.httpClientAdapter as Http2Adapter).fallbackAdapter,
    );
    final interceptors = h11.interceptors;
    for (var i = 0; i < interceptors.length; i++) {
      final elem = interceptors[i];
      if (elem is RetryInterceptor) {
        interceptors[i] = elem.copyWith(client: h11);
        break;
      }
    }
    return h11;
  }

  static Timer? _networkChangeDebounce;

  static void _onConnectivityChanged(List<ConnectivityResult> result) {
    if (listEquals(result, const [ConnectivityResult.none])) {
      NetStatus.notifyOffline();
      return;
    }
    // 网络恢复：通知页面补拉（页面只在自身处于错误态时才补拉）
    NetStatus.notifyRestored();
    _networkChangeDebounce?.cancel();
    _networkChangeDebounce = Timer(
      const Duration(milliseconds: 500),
      _onNetworkChanged,
    );
  }

  static void _watchConnectivity() {
    Connectivity().onConnectivityChanged.skip(1).listen(_onConnectivityChanged);
  }

  static (IOHttpClientAdapter, ConnectionManager?) _createPool() {
    final bool enableSystemProxy;
    late final String systemProxyHost;
    late final int? systemProxyPort;
    if (Pref.enableSystemProxy) {
      systemProxyHost = Pref.systemProxyHost;
      systemProxyPort = int.tryParse(Pref.systemProxyPort);
      enableSystemProxy = systemProxyPort != null && systemProxyHost.isNotEmpty;
    } else {
      enableSystemProxy = false;
    }

    final http11Adapter = IOHttpClientAdapter(
      createHttpClient: enableSystemProxy
          ? () => HttpClient()
              ..idleTimeout = HttpTimeout.idle
              ..maxConnectionsPerHost = HttpTimeout.maxConnectionsPerHost
              ..autoUncompress = false
              ..findProxy = ((_) => 'PROXY $systemProxyHost:$systemProxyPort')
              ..badCertificateCallback = (cert, host, port) => true
          : () => HttpClient()
              ..idleTimeout = HttpTimeout.idle
              ..maxConnectionsPerHost = HttpTimeout.maxConnectionsPerHost
              ..autoUncompress = false, // Http2Adapter没有自动解压, 统一行为
    );

    // 本机解析代理：HTTP/2 通道的 socket 由 ConnectionManager 自己建，只有把代理
    // 交给它，自解析才能覆盖到默认开启的 HTTP/2 主链路。用户自己开了系统代理时
    // 让位（proxySpec 返回 null），交回原有的系统代理链路。
    //
    // Pref.netDirect（默认开）时不用本机代理：自解析隧道每条连接都要重新解析+建连+
    // TLS 且不复用上游，实测比直连慢 2~3 倍；全程 HTTPS+SNI 下自解析收益很小。
    final dnsProxyPort =
        !Pref.netDirect && !enableSystemProxy && DnsProxy.instance.available
        ? DnsProxy.instance.port
        : 0;
    final connectionManager = _enableHttp2
        ? ConnectionManager(
            // 同时声明 http/1.1：只提供 http/1.1 的服务端（RFC 7301 严格实现）
            // 会在 TLS 握手阶段以 no_application_protocol 拒绝仅声明 h2 的客户端。
            supportedProtocols: const ['h2', 'http/1.1'],
            idleTimeout: HttpTimeout.idle,
            onClientCreate: enableSystemProxy
                ? (_, config) => config
                    ..proxy = Uri(
                      scheme: 'http',
                      host: systemProxyHost,
                      port: systemProxyPort,
                    )
                    ..onBadCertificate = (_) => true
                : dnsProxyPort > 0
                ? (_, config) {
                    config.proxy = Uri(
                      scheme: 'http',
                      host: '127.0.0.1',
                      port: dnsProxyPort,
                    );
                    if (Pref.badCertificateCallback) {
                      config.onBadCertificate = (_) => true;
                    }
                  }
                : Pref.badCertificateCallback
                ? (_, config) => config.onBadCertificate = (_) => true
                : null,
          )
        : null;
    return (http11Adapter, connectionManager);
  }

  /// 供设置项调用：切换「网络直连」后立即重建连接池，不必重启 App。
  static void resetAdapters() => _resetAdaptersForNetworkChange();

  @pragma('vm:notify-debugger-on-exception')
  static void _resetAdaptersForNetworkChange() {
    try {
      final (h11, connectionManager) = _createPool();
      if (connectionManager != null) {
        (dio.httpClientAdapter as Http2Adapter)
          ..connectionManager.close(force: true)
          ..connectionManager = connectionManager
          ..fallbackAdapter.close(force: true)
          ..fallbackAdapter = h11;
        _http11Dio?.httpClientAdapter = h11;
      } else {
        dio
          ..httpClientAdapter.close(force: true)
          ..httpClientAdapter = h11;
      }
    } catch (_) {}
  }

  /// 换网后的自愈：重建连接池 + 作废旧网络下的 CDN 评分 + 地区识别重新判定。
  ///
  /// 只重建池是不够的：旧的实测评分和地区判定同样绑在旧网络上，一起作废才能
  /// 让下一波取流按新网络重新挑选节点。
  static void _onNetworkChanged() {
    _resetAdaptersForNetworkChange();
    try {
      CdnSpeedTest.reset();
      CdnRegionResolver.invalidateAndRedetect();
      // 解析结果与代理都绑在旧网络上，一起作废重建，新网络下的第一条请求
      // 才不会拿着旧 IP 去连
      DnsResolver.invalidate();
      unawaited(DnsProxy.instance.restart());
      // 主机健康度与并发闸门也绑在旧网络上，一起重置
      HostHealth.instance.reset();
      HostLimiter.instance.reset();
    } catch (_) {}
  }

  /*
   * config it and create
   */
  Request._internal() {
    //BaseOptions、Options、RequestOptions 都可以配置参数，优先级别依次递增，且可以根据优先级别覆盖参数
    BaseOptions options = BaseOptions(
      //请求基地址,可以包含子路径
      baseUrl: HttpString.apiBaseUrl,
      //连接服务器超时时间，单位是毫秒.
      connectTimeout: HttpTimeout.connect,
      //响应流上前后两次接受到数据的间隔，单位为毫秒。
      receiveTimeout: HttpTimeout.receive,
      // 发送超时：POST 体积较大时用（A3.2 超时分层）
      sendTimeout: HttpTimeout.send,
      //Http请求头.
      headers: {
        // 用本客户端自己的标识，不冒充浏览器或官方 B 站客户端。
        'user-agent': _userAgent,
        if (!_enableHttp2) 'connection': 'keep-alive',
        'accept-encoding': 'br,gzip',
      },
      responseDecoder: _responseDecoder, // Http2Adapter没有自动解压
      persistentConnection: true,
    );

    final (h11, connectionManager) = _createPool();

    dio = Dio(options)
      ..httpClientAdapter = _enableHttp2
          ? Http2Adapter(connectionManager, fallbackAdapter: h11)
          : h11;

    // 先于其他Interceptor
    if (Pref.retryCount != 0) {
      dio.interceptors.add(
        RetryInterceptor(
          dio,
          Pref.retryCount,
          Pref.retryDelay,
        ),
      );
    }

    // 并发闸门（A3.4）：同一主机的并发请求超过上限就排队，避免抢带宽拖慢首帧
    dio.interceptors.add(HostLimiterInterceptor());

    // 日志拦截器 输出请求、响应内容
    if (kDebugMode) {
      dio.interceptors.add(
        LogInterceptor(
          request: false,
          requestHeader: false,
          responseHeader: false,
        ),
      );
    }

    dio
      ..transformer = BackgroundTransformer()
      ..options.validateStatus = (int? status) {
        return status != null && status >= 200 && status < 300;
      };

    // 网络变化自愈全平台启用：此前只有 iOS 监听，Android/桌面在 WiFi↔蜂窝、
    // VPN 开关后继续复用已死的旧连接，是「点进去一直 0%」的典型诱因之一。
    _watchConnectivity();
  }

  /*
   * get请求
   */
  Future<Response> get<T>(
    String url, {
    Map<String, dynamic>? queryParameters,
    Options? options,
    CancelToken? cancelToken,
  }) async {
    try {
      return await dio.get<T>(
        url,
        queryParameters: queryParameters,
        options: options,
        cancelToken: cancelToken,
      );
    } on DioException catch (e) {
      return Response(
        data: {
          'message': await AccountManager.dioError(e),
        }, // 将自定义 Map 数据赋值给 Response 的 data 属性
        statusCode: e.response?.statusCode ?? -1,
        requestOptions: e.requestOptions,
      );
    }
  }

  /*
   * post请求
   */
  Future<Response> post<T>(
    String url, {
    Object? data,
    Map<String, dynamic>? queryParameters,
    Options? options,
    CancelToken? cancelToken,
  }) async {
    // if (kDebugMode) debugPrint('post-data: $data');
    try {
      return await dio.post<T>(
        url,
        data: data,
        queryParameters: queryParameters,
        options: options,
        cancelToken: cancelToken,
      );
    } on DioException catch (e) {
      AccountManager.toast(e);
      return Response(
        data: {
          'message': await AccountManager.dioError(e),
        }, // 将自定义 Map 数据赋值给 Response 的 data 属性
        statusCode: e.response?.statusCode ?? -1,
        requestOptions: e.requestOptions,
      );
    }
  }

  /*
   * 下载文件
   */
  Future<Response> downloadFile(
    String urlPath,
    String savePath, {
    CancelToken? cancelToken,
  }) async {
    try {
      return await dio.download(
        urlPath,
        savePath,
        cancelToken: cancelToken,
        // onReceiveProgress: (int count, int total) {
        // 进度
        // if (kDebugMode) debugPrint("$count $total");
        // },
      );
      // if (kDebugMode) debugPrint('downloadFile success: ${response.data}');
    } on DioException catch (e) {
      // if (kDebugMode) debugPrint('downloadFile error: $e');
      return Response(
        data: {
          'message': await AccountManager.dioError(e),
        },
        statusCode: e.response?.statusCode ?? -1,
        requestOptions: e.requestOptions,
      );
    }
  }

  static List<int> responseBytesDecoder(
    List<int> responseBytes,
    Map<String, List<String>> headers,
  ) => switch (headers['content-encoding']?.firstOrNull) {
    'gzip' => gzip.convert(responseBytes),
    'br' => brotli.convert(responseBytes),
    _ => responseBytes,
  };

  static String _responseDecoder(
    List<int> responseBytes,
    RequestOptions options,
    ResponseBody responseBody,
  ) => utf8.decode(
    responseBytesDecoder(responseBytes, responseBody.headers),
    allowMalformed: true,
  );
}
