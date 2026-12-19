// Android output lifecycle adapted from media_kit's AndroidVideoController.
// Copyright © 2021 & onwards, Hitesh Kumar Saini <saini123hitesh@gmail.com>.
// MIT license. See MEDIA_KIT_LICENSE.txt in this directory.
// Source commit 34610dafebdd20550dacb41c98a99fd06949f9c7.
import 'dart:async';
import 'dart:io' show Platform;

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';
import 'package:media_kit/media_kit.dart';
// ignore: implementation_imports
import 'package:media_kit_video/src/video_controller/platform_video_controller.dart';
import 'package:synchronized/synchronized.dart';

import 'vr_video_format.dart';

/// Owns both Android outputs so media-kit's own load and size listeners cannot
/// reattach the Flutter texture over the Cardboard surface during playback.
class CardboardVideoController extends PlatformVideoController {
  CardboardVideoController._(super.player, super.configuration);

  static const _textureChannel = MethodChannel('com.alexmercerind/media_kit_video');
  static const _vrChannel = MethodChannel('PiliNara/CardboardVideo');
  static final Map<int, CardboardVideoController> _controllers = {};
  static final List<CardboardVideoController> _playbackOrder = [];
  static CardboardVideoController? _foreground;
  static bool _handlersInstalled = false;

  final ValueNotifier<bool> nativeVideoActive = ValueNotifier(false);
  final ValueNotifier<VrVideoFormat> format = ValueNotifier(const VrVideoFormat());
  final ValueNotifier<String?> outputError = ValueNotifier(null);
  final _lock = Lock();
  StreamSubscription<VideoParams>? _videoParamsSubscription;
  int? _textureWid;
  int? _vrToken;
  int? _vrWid;
  int _width = 0;
  int _height = 0;
  bool _disposed = false;
  bool _loaded = false;
  int _mediaEpoch = 0;

  String get _vo => configuration.vo ?? 'gpu';

  /// All Android players share one output implementation and its channel handler.
  /// Other platforms keep media-kit's original platform selection.
  static Future<PlatformVideoController> createForPlatform(
    Player player, {
    VideoControllerConfiguration configuration =
        const VideoControllerConfiguration(),
  }) => Platform.isAndroid
      ? create(player, configuration: configuration)
      : PlatformVideoController.create(player, configuration: configuration);

  static Future<CardboardVideoController> create(
    Player player, {
    VideoControllerConfiguration configuration = const VideoControllerConfiguration(),
  }) async {
    final existing = _controllers[player.handle];
    if (existing != null) return existing;
    _installHandlers();
    final controller = CardboardVideoController._(player, configuration);
    _controllers[player.handle] = controller;
    try {
      final data = await _textureChannel.invokeMapMethod<String, dynamic>(
        'VideoOutputManager.Create', {'handle': player.handle.toString()},
      );
      controller.id.value = data?['id'] as int?;
      if (controller.id.value == null) {
        throw StateError('media-kit 未能创建 Android 视频纹理');
      }
      for (final option in {
        'vo': 'null',
        'hwdec': configuration.hwdec ??
            (configuration.enableHardwareAcceleration ? 'auto-safe' : 'no'),
        'vid': 'auto',
        'opengl-es': 'yes',
        'force-window': 'yes',
        'gpu-context': 'android',
        'sub-use-margins': 'no',
        'sub-font-provider': 'none',
        'sub-scale-with-window': 'yes',
        'hwdec-codecs': 'h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1',
      }.entries) {
        player.setOption(option.key, option.value);
      }
      player.onLoadHooks.add(controller._onLoad);
      player.onUnloadHooks.add(controller._onUnload);
      player.release.add(controller._dispose);
      controller._videoParamsSubscription = player.stream.videoParams.listen(
        controller._onVideoParams,
      );
      return controller;
    } catch (_) {
      _controllers.remove(player.handle);
      await _textureChannel.invokeMethod<void>('VideoOutputManager.Dispose', {
        'handle': player.handle.toString(),
      });
      rethrow;
    }
  }

  static void _installHandlers() {
    if (_handlersInstalled) return;
    _handlersInstalled = true;
    _textureChannel.setMethodCallHandler((call) async {
      if (call.method != 'VideoOutput.WaitUntilFirstFrameRenderedNotify') return;
      final data = call.arguments as Map;
      final controller = _controllers[data['handle']];
      controller?._completeFirstFrame();
    });
    _vrChannel.setMethodCallHandler((call) async {
      if (call.method == 'outputChanged') {
        final data = call.arguments as Map?;
        final unavailableToken = data?['retiredToken'] as int?;
        // Returning only after mpv has detached is the native release handshake.
        for (final controller in List.of(_controllers.values)) {
          if (unavailableToken != null && controller._vrToken == unavailableToken) {
            await controller._detachRetiredOutput(unavailableToken);
          }
        }
        // A fresh surface will arrive after the retired output is released.
        if (data?['available'] == true) {
          await _foreground?._syncOutput();
        }
        return true;
      }
      if (call.method == 'videoFrameAvailable') {
        final data = call.arguments as Map?;
        for (final controller in _controllers.values) {
          if (controller._vrToken == data?['token']) {
            controller._completeFirstFrame();
          }
        }
      }
      return null;
    });
  }

  void _completeFirstFrame() {
    if (!waitUntilFirstFrameRenderedCompleter.isCompleted) {
      waitUntilFirstFrameRenderedCompleter.complete();
    }
  }

  Future<void> _onLoad() => _lock.synchronized(() async {
    if (_disposed) return;
    final previous = _foreground;
    _playbackOrder
      ..remove(this)
      ..add(this);
    _foreground = this;
    if (previous != null && !identical(previous, this)) {
      unawaited(previous._syncOutput());
    }
    _loaded = true;
    _mediaEpoch++;
    _width = 0;
    _height = 0;
    _detachMpv();
    await _releaseVrReference();
    final data = await _textureChannel.invokeMapMethod<String, dynamic>(
      'VideoOutputManager.CreateSurface', {'handle': player.handle.toString()},
    );
    _textureWid = data?['wid'] as int?;
    // Attach only after videoParams supplies the real buffer size.
  });

  Future<void> _onUnload() => _lock.synchronized(() async {
    if (_disposed) return;
    _loaded = false;
    _mediaEpoch++;
    _restorePreviousForeground();
    _detachMpv();
    await _releaseVrReference();
    _width = 0;
    _height = 0;
  });

  void _restorePreviousForeground() {
    _playbackOrder.remove(this);
    if (!identical(_foreground, this)) return;
    _foreground = _playbackOrder.isEmpty ? null : _playbackOrder.last;
    final foreground = _foreground;
    if (foreground != null) unawaited(foreground._syncOutput());
  }

  void _onVideoParams(VideoParams params) {
    final epoch = _mediaEpoch;
    final displayWidth = params.dw ?? 0;
    final displayHeight = params.dh ?? 0;
    if (displayWidth <= 0 || displayHeight <= 0) return;
    final rotated = params.rotate != 0 && params.rotate != 180;
    final width = rotated ? displayHeight : displayWidth;
    final height = rotated ? displayWidth : displayHeight;
    unawaited(_lock.synchronized(() async {
      if (_disposed || !_loaded || epoch != _mediaEpoch) return;
      _width = width;
      _height = height;
      await _applyOutputSafely();
    }));
  }

  Future<void> _syncOutput() => _lock.synchronized(() async {
    if (!_disposed && _loaded && _width > 0 && _height > 0) {
      await _applyOutputSafely();
    }
  });

  Future<void> _applyOutputSafely() async {
    try {
      await _applyOutput();
    } catch (error) {
      debugPrint('Cardboard video output failed: $error');
      outputError.value = 'Cardboard 视频输出失败，已尝试恢复普通画面';
      _detachMpv();
      await _releaseVrReference();
      if (_textureWid != null && _width > 0 && _height > 0) {
        await _textureChannel.invokeMethod<void>('VideoOutputManager.SetSurfaceTextureSize', {
          'handle': player.handle.toString(),
          'width': _width.toString(),
          'height': _height.toString(),
        });
        _attachMpv(_textureWid!, _width, _height);
        rect.value = Rect.fromLTWH(0, 0, _width.toDouble(), _height.toDouble());
      }
    }
  }

  Future<void> _applyOutput() async {
    final width = _width;
    final height = _height;
    if (width <= 0 || height <= 0 || _textureWid == null) return;
    Map<String, dynamic>? native;
    if (identical(_foreground, this)) {
      try {
        native = await _vrChannel.invokeMapMethod<String, dynamic>('acquireOutput', {
          'width': width,
          'height': height,
          'owner': player.handle.toString(),
        });
      } on MissingPluginException {
        // Normal 2D playback remains available without a Cardboard host.
      } on PlatformException catch (error) {
        outputError.value = error.message ?? '无法连接 Cardboard 视频输出';
      }
    }
    final wid = native?['wid'] as int?;
    final token = native?['token'] as int?;
    if (wid != null && wid != 0 && token != null) {
      if (_vrToken != token) {
        _detachMpv();
        await _releaseVrReference();
        _vrToken = token;
        _vrWid = wid;
      }
      await _vrChannel.invokeMethod<void>('configureVideo', format.value.toNative());
      _attachMpv(_vrWid!, width, height);
      nativeVideoActive.value = true;
      outputError.value = null;
    } else {
      if (_vrToken != null) {
        _detachMpv();
        await _releaseVrReference();
      }
      await _textureChannel.invokeMethod<void>('VideoOutputManager.SetSurfaceTextureSize', {
        'handle': player.handle.toString(),
        'width': width.toString(),
        'height': height.toString(),
      });
      _attachMpv(_textureWid!, width, height);
      nativeVideoActive.value = false;
    }
    rect.value = Rect.fromLTWH(0, 0, width.toDouble(), height.toDouble());
  }

  void _attachMpv(int wid, int width, int height) {
    // The buffer is sized by Android before these properties are assigned.
    player.setOption('android-surface-size', '${width}x$height');
    player.setOption('wid', wid.toString());
    player.setOption('vo', _vo);
  }

  void _detachMpv() {
    player.setOption('vo', 'null');
    player.setOption('wid', '0');
  }

  Future<void> _releaseVrReference() async {
    final token = _vrToken;
    _vrToken = null;
    _vrWid = null;
    nativeVideoActive.value = false;
    if (token == null) return;
    await _vrChannel.invokeMethod<void>('releaseOutput', {
      'token': token, 'owner': player.handle.toString(),
    });
  }

  Future<void> _detachRetiredOutput(int token) => _lock.synchronized(() async {
    if (_vrToken != token) return;
    if (!_disposed) _detachMpv();
    await _releaseVrReference();
    if (!_disposed && _loaded && _textureWid != null && _width > 0 && _height > 0) {
      await _textureChannel.invokeMethod<void>('VideoOutputManager.SetSurfaceTextureSize', {
        'handle': player.handle.toString(),
        'width': _width.toString(),
        'height': _height.toString(),
      });
      _attachMpv(_textureWid!, _width, _height);
    }
  });

  Future<void> setFormat(VrVideoFormat value) async {
    if (_disposed || format.value == value) return;
    if (identical(_foreground, this)) {
      await _vrChannel.invokeMethod<void>('configureVideo', value.toNative());
    }
    format.value = value;
  }

  @override
  Future<void>? setSize({int? width, int? height}) {
    // The Cardboard renderer derives its buffer size from decoded videoParams.
    // Keep the platform API a harmless no-op instead of throwing when an upstream
    // layout asks for an optional fixed texture size.
    return null;
  }

  Future<void> _dispose() => _lock.synchronized(() async {
    if (_disposed) return;
    _disposed = true;
    _loaded = false;
    await _videoParamsSubscription?.cancel();
    _controllers.remove(player.handle);
    _restorePreviousForeground();
    // Player.release runs before mpv_destroy, matching the upstream output lifecycle.
    _detachMpv();
    await _releaseVrReference();
    await _textureChannel.invokeMethod<void>('VideoOutputManager.Dispose', {
      'handle': player.handle.toString(),
    });
    nativeVideoActive.dispose();
    format.dispose();
    outputError.dispose();
  });
}
