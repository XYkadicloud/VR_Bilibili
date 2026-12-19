import 'dart:async' show FutureOr, unawaited;

import 'package:PiliPlus/utils/storage.dart';
import 'package:flutter/services.dart';
import 'package:flutter/semantics.dart';
import 'package:flutter/widgets.dart';
import 'package:PiliPlus/pages/vr/vr_spatial_workspace.dart';

typedef VrSpatialAction = FutureOr<void> Function();

/// Owns the Dart side of the Android Cardboard compositor session.
///
/// Native rendering receives panel crops and sends confirmed gaze actions back through the
/// Flutter page. Android maps a confirmed atlas point to a normal Flutter touch event, so the
/// existing PiliBabel buttons, confirmations, and page controllers remain authoritative.
/// The native panel check only filters empty space. It does not prove that a point is a button.
class CardboardVrService {
  CardboardVrService._() {
    _channel.setMethodCallHandler(_handleNativeCall);
  }

  static final CardboardVrService instance = CardboardVrService._();

  static const MethodChannel _channel = MethodChannel('PiliNara/CardboardVR');

  static const String _controllerMappingStorageKey =
      'vrControllerMapping';
  static const String _gazeDwellStorageKey = 'vrGazeDwellEnabled';
  static const int dwellDurationMs = 1250;

  static const Map<String, int> defaultControllerMapping = {
    'togglePlayback': 108, // KEYCODE_BUTTON_START
    'seekBack': 102, // KEYCODE_BUTTON_L1
    'seekForward': 103, // KEYCODE_BUTTON_R1
    'previousVideo': 21, // KEYCODE_DPAD_LEFT
    'nextVideo': 22, // KEYCODE_DPAD_RIGHT
    'toggleDiscussion': 99, // KEYCODE_BUTTON_X
    'scrollDiscussionUp': 19, // KEYCODE_DPAD_UP
    'scrollDiscussionDown': 20, // KEYCODE_DPAD_DOWN
    'showControllerSettings': 100, // KEYCODE_BUTTON_Y
    'toggleCinema': 105, // KEYCODE_BUTTON_R2
    'recenter': 109, // KEYCODE_BUTTON_SELECT
    'back': 97, // KEYCODE_BUTTON_B
  };

  static const Map<String, String> controllerActionLabels = {
    'togglePlayback': '播放 / 暂停',
    'seekBack': '快退 10 秒',
    'seekForward': '快进 10 秒',
    'previousVideo': '上一个视频 / 分 P',
    'nextVideo': '下一个视频 / 分 P',
    'toggleDiscussion': '切换右侧窗口',
    'scrollDiscussionUp': '列表向上滚动',
    'scrollDiscussionDown': '列表向下滚动',
    'showControllerSettings': '打开操控设置',
    'toggleCinema': '切换全屏影院',
    'recenter': '回正视角',
    'back': '返回',
  };

  static const List<int> availableControllerKeys = [
    19, // KEYCODE_DPAD_UP
    20, // KEYCODE_DPAD_DOWN
    21, // KEYCODE_DPAD_LEFT
    22, // KEYCODE_DPAD_RIGHT
    97, // KEYCODE_BUTTON_B
    99, // KEYCODE_BUTTON_X
    100, // KEYCODE_BUTTON_Y
    102, // KEYCODE_BUTTON_L1
    103, // KEYCODE_BUTTON_R1
    104, // KEYCODE_BUTTON_L2
    105, // KEYCODE_BUTTON_R2
    108, // KEYCODE_BUTTON_START
    109, // KEYCODE_BUTTON_SELECT
    110, // KEYCODE_BUTTON_MODE
  ];

  static const Map<int, String> controllerKeyLabels = {
    4: '系统返回',
    19: '方向键上',
    20: '方向键下',
    21: '方向键左',
    22: '方向键右',
    23: '方向键确认',
    96: 'A',
    97: 'B',
    99: 'X',
    100: 'Y',
    102: 'L1',
    103: 'R1',
    104: 'L2',
    105: 'R2',
    108: 'START',
    109: 'SELECT',
    110: 'MODE',
  };

  final ValueNotifier<bool> isActive = ValueNotifier(false);
  final ValueNotifier<bool> cinemaMode = ValueNotifier(false);
  final ValueNotifier<bool> modalActive = ValueNotifier(false);
  /// Whether gaze may activate the topmost modal's controls.
  final ValueNotifier<bool> modalDwellEnabled = ValueNotifier(true);
  /// True when the Cardboard session began from the home workspace.
  /// Video detail routes sit above that workspace and should pop back into it.
  bool homeSessionActive = false;
  /// Dwell activation is opt-in. Looking at a control alone is safe by default.
  final ValueNotifier<bool> gazeDwellEnabled = ValueNotifier(false);
  final ValueNotifier<Map<String, int>> controllerMapping =
      ValueNotifier(Map.unmodifiable(defaultControllerMapping));

  SemanticsHandle? _semanticsHandle;
  Object? _actionOwner;
  Map<String, VrSpatialAction> _actions = const {};
  final Map<Object, Map<String, VrSpatialAction>> _modalActions = {};
  final Map<Object, bool> _modalDwellPolicies = {};
  Future<void> _sessionOperation = Future<void>.value();
  bool _mainPanelIsVideo = false;
  int _sessionEpoch = 0;

  // Serialize transitions so an exit requested while native enter is pending
  // cannot leave an invisible Cardboard session attached to the activity.
  Future<void> _serializeSession(Future<void> Function() operation) {
    final next = _sessionOperation.then((_) => operation());
    _sessionOperation = next.then<void>(
      (_) {},
      onError: (Object error, StackTrace stackTrace) {},
    );
    return next;
  }

  Future<void> enter() => _serializeSession(_enter);

  Future<void> _enter() async {
    if (isActive.value) return;
    _sessionEpoch++;
    await loadControllerMapping();
    await loadInteractionSettings();
    _semanticsHandle ??= SemanticsBinding.instance.ensureSemantics();
    try {
      await _syncControllerMapping();
      await _syncInteractionSettings();
      final accepted = await _channel.invokeMethod<bool>('enter');
      if (accepted != true) {
        throw PlatformException(
          code: 'cardboard_unavailable',
          message: 'Cardboard 空间渲染器无法启动',
        );
      }
    } catch (_) {
      _semanticsHandle?.dispose();
      _semanticsHandle = null;
      rethrow;
    }
    cinemaMode.value = false;
    isActive.value = true;
  }

  Future<void> exit() => _serializeSession(_exit);

  Future<void> _exit() async {
    if (!isActive.value) return;
    _sessionEpoch++;
    try {
      await _channel.invokeMethod<void>('exit');
    } finally {
      cinemaMode.value = false;
      isActive.value = false;
      homeSessionActive = false;
      _modalActions.clear();
      _modalDwellPolicies.clear();
      modalActive.value = false;
      modalDwellEnabled.value = true;
      _mainPanelIsVideo = false;
      _semanticsHandle?.dispose();
      _semanticsHandle = null;
    }
  }

  Future<void> toggleCinema() async {
    if (!isActive.value) return;
    final next = !cinemaMode.value;
    _sessionEpoch++;
    cinemaMode.value = next;
  }

  Future<void> recenter() =>
      _channel.invokeMethod<void>('recenter');

  /// Called after the Flutter atlas has laid out. Viewport coordinates are logical pixels.
  Future<void> updateVisiblePanels(List<VrPanelRect> panels) async {
    if (!isActive.value) return;
    await _channel.invokeMethod<void>('configurePanels', {
      'cinema': cinemaMode.value,
      'panels': [
        for (final panel in panels)
          {
            'id': panel.id.stableId,
            'atlasRect': {
              'left': panel.atlasRect.left,
              'top': panel.atlasRect.top,
              'right': panel.atlasRect.right,
              'bottom': panel.atlasRect.bottom,
            },
          },
      ],
      'sessionEpoch': _sessionEpoch,
    });
  }

  Future<void> blockPendingGaze() async {
    _sessionEpoch++;
    if (!isActive.value) return;
    await _channel.invokeMethod<void>('blockGaze');
  }

  /// Preserve valid bindings when later versions add controller actions.
  /// Invalid or duplicate entries fall back to the non-conflicting defaults.
  Future<void> loadControllerMapping() async {
    final stored = GStorage.setting.get(_controllerMappingStorageKey);
    final parsed = <String, int>{};
    if (stored is Map) {
      for (final entry in stored.entries) {
        if (entry.key is String && entry.value is int) {
          parsed[entry.key as String] = entry.value as int;
        }
      }
    }
    final previousSettingsKey = parsed.remove('showPlayerSettings');
    if (previousSettingsKey != null) {
      parsed.putIfAbsent('showControllerSettings', () => previousSettingsKey);
    }

    final unique = parsed.values.toSet().length == parsed.length;
    final allKeysAvailable = parsed.values.every(availableControllerKeys.contains);
    final knownActions = parsed.keys.every(defaultControllerMapping.containsKey);
    final updated = unique && allKeysAvailable && knownActions
        ? Map<String, int>.from(parsed)
        : <String, int>{};
    final usedKeys = updated.values.toSet();
    for (final entry in defaultControllerMapping.entries) {
      if (updated.containsKey(entry.key)) continue;
      final key = usedKeys.contains(entry.value)
          ? availableControllerKeys.firstWhere((key) => !usedKeys.contains(key))
          : entry.value;
      updated[entry.key] = key;
      usedKeys.add(key);
    }
    final resolved = Map<String, int>.unmodifiable(updated);

    controllerMapping.value = resolved;
    if (parsed.length != resolved.length || !unique || !allKeysAvailable ||
        !knownActions ||
        previousSettingsKey != null) {
      await GStorage.setting.put(
        _controllerMappingStorageKey,
        Map<String, int>.from(resolved),
      );
    }
  }

  Future<void> loadInteractionSettings() async {
    final stored = GStorage.setting.get(_gazeDwellStorageKey);
    gazeDwellEnabled.value = stored is bool ? stored : false;
  }

  /// Save before synchronizing, and restore both sides if the native call fails.
  Future<void> setGazeDwellEnabled(bool enabled) async {
    if (enabled == gazeDwellEnabled.value) return;
    final previous = gazeDwellEnabled.value;
    try {
      await GStorage.setting.put(_gazeDwellStorageKey, enabled);
      if (isActive.value) {
        await _channel.invokeMethod<void>('configureInteraction', {
          'gazeDwellEnabled': enabled,
          'dwellDurationMs': dwellDurationMs,
          'modalActive': modalActive.value,
          'modalDwellEnabled': modalDwellEnabled.value,
          'mainPanelIsVideo': _mainPanelIsVideo,
        });
        await blockPendingGaze();
      }
      gazeDwellEnabled.value = enabled;
    } catch (_) {
      await GStorage.setting.put(_gazeDwellStorageKey, previous);
      if (isActive.value) {
        try {
          await _syncInteractionSettings();
        } catch (_) {
          // Preserve the original failure for the settings window to report.
        }
      }
      rethrow;
    }
  }

  Future<void> _syncInteractionSettings() =>
      _channel.invokeMethod<void>('configureInteraction', {
        'gazeDwellEnabled': gazeDwellEnabled.value,
        'dwellDurationMs': dwellDurationMs,
        'modalActive': modalActive.value,
        'modalDwellEnabled': modalDwellEnabled.value,
        'mainPanelIsVideo': _mainPanelIsVideo,
      });

  void registerModal(
    Object owner,
    Map<String, VrSpatialAction> actions, {
    bool allowGazeDwell = true,
  }) {
    _modalActions[owner] = Map.unmodifiable(actions);
    _modalDwellPolicies[owner] = allowGazeDwell;
    modalActive.value = true;
    modalDwellEnabled.value = _modalDwellPolicies.values.last;
    unawaited(_syncInteractionSettings());
    unawaited(blockPendingGaze());
  }

  void unregisterModal(Object owner) {
    if (_modalActions.remove(owner) == null) return;
    _modalDwellPolicies.remove(owner);
    modalActive.value = _modalActions.isNotEmpty;
    modalDwellEnabled.value = _modalDwellPolicies.isEmpty
        ? true
        : _modalDwellPolicies.values.last;
    if (isActive.value) {
      unawaited(_syncInteractionSettings());
      unawaited(blockPendingGaze());
    }
  }

  /// Persist one change and synchronize it with Android's controller router.
  /// Throws [ArgumentError] for unsupported keys or a key already assigned elsewhere.
  Future<void> setControllerActionKey(String action, int keyCode) async {
    if (!defaultControllerMapping.containsKey(action)) {
      throw ArgumentError.value(action, 'action', '未知的手柄操作');
    }
    if (!availableControllerKeys.contains(keyCode)) {
      throw ArgumentError.value(keyCode, 'keyCode', '不支持的手柄按键');
    }
    if (controllerMapping.value.entries.any(
      (entry) => entry.key != action && entry.value == keyCode,
    )) {
      throw ArgumentError.value(keyCode, 'keyCode', '该按键已分配给其他操作');
    }

    final previous = controllerMapping.value;
    final updated = Map<String, int>.unmodifiable({
      ...previous,
      action: keyCode,
    });
    try {
      await GStorage.setting.put(
        _controllerMappingStorageKey,
        Map<String, int>.from(updated),
      );
      if (isActive.value) {
        await _channel.invokeMethod<void>(
          'configureControllerMapping',
          {'mapping': updated},
        );
        await blockPendingGaze();
      }
      controllerMapping.value = updated;
    } catch (_) {
      await GStorage.setting.put(
        _controllerMappingStorageKey,
        Map<String, int>.from(previous),
      );
      if (isActive.value) {
        try {
          await _syncControllerMapping();
        } catch (_) {
          // Keep the first error so the UI can explain that saving failed.
        }
      }
      rethrow;
    }
  }

  Future<void> resetControllerMapping() async {
    final defaults = Map<String, int>.unmodifiable(defaultControllerMapping);
    final previous = controllerMapping.value;
    try {
      await GStorage.setting.put(
        _controllerMappingStorageKey,
        Map<String, int>.from(defaults),
      );
      if (isActive.value) {
        await _channel.invokeMethod<void>(
          'configureControllerMapping',
          {'mapping': defaults},
        );
        await blockPendingGaze();
      }
      controllerMapping.value = defaults;
    } catch (_) {
      await GStorage.setting.put(
        _controllerMappingStorageKey,
        Map<String, int>.from(previous),
      );
      if (isActive.value) {
        try {
          await _syncControllerMapping();
        } catch (_) {
          // Keep the first error so the UI can explain that saving failed.
        }
      }
      rethrow;
    }
  }

  Future<void> _syncControllerMapping() => _channel.invokeMethod<void>(
        'configureControllerMapping',
        {'mapping': controllerMapping.value},
      );

  void bindActions(
    Object owner,
    Map<String, VrSpatialAction> actions, {
    bool mainPanelIsVideo = false,
  }) {
    final ownerChanged = !identical(owner, _actionOwner);
    final contentChanged = _mainPanelIsVideo != mainPanelIsVideo;
    _mainPanelIsVideo = mainPanelIsVideo;
    _actionOwner = owner;
    _actions = Map.unmodifiable(actions);
    if (ownerChanged && isActive.value) {
      _sessionEpoch++;
      unawaited(_channel.invokeMethod<void>('blockGaze'));
    }
    if (contentChanged && isActive.value) {
      unawaited(_syncInteractionSettings());
    }
  }

  bool unbindActions(Object owner) {
    if (!identical(owner, _actionOwner)) return false;
    _actionOwner = null;
    _actions = const {};
    return true;
  }

  Future<void> _handleNativeCall(MethodCall call) async {
    if (call.method == 'onControllerAction') {
      if (!isActive.value) return;
      final payload = call.arguments;
      final actionName = payload is Map
          ? payload['action'] as String?
          : payload is String
          ? payload
          : null;
      if (modalActive.value) {
        final modalActions = _modalActions.values.last;
        final modalAction = modalActions[actionName];
        if (modalAction != null) {
          await Future<void>.sync(modalAction);
          await blockPendingGaze();
        } else if (actionName == 'recenter') {
          await recenter();
        }
        return;
      }
      final action = _actions[actionName];
      if (actionName == 'back' && action == null) {
        await exit();
        return;
      }
      if (action != null) {
        await Future<void>.sync(action);
        await blockPendingGaze();
      }
      return;
    }
  }

  void dispose() {
    _sessionEpoch++;
    _channel.setMethodCallHandler(null);
    _semanticsHandle?.dispose();
    _semanticsHandle = null;
    isActive.dispose();
    cinemaMode.dispose();
    modalActive.dispose();
    modalDwellEnabled.dispose();
    controllerMapping.dispose();
    gazeDwellEnabled.dispose();
  }
}
