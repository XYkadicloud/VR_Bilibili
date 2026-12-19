import 'dart:math' as math;

import 'package:flutter/foundation.dart' show immutable, listEquals;
import 'package:flutter/material.dart';
import 'package:PiliPlus/pages/vr/vr_theme.dart';

/// Stable identifiers shared with the native Cardboard compositor.
enum VrPanelId {
  main('main'),
  details('details'),
  comments('comments'),
  controls('controls'),
  dock('dock');

  const VrPanelId(this.stableId);

  final String stableId;
}

/// The atlas crop and its visible rectangle in Flutter logical viewport pixels.
@immutable
class VrPanelRect {
  const VrPanelRect({
    required this.id,
    required this.atlasRect,
    required this.viewportRect,
  });

  final VrPanelId id;
  final Rect atlasRect;
  final Rect viewportRect;

  @override
  bool operator ==(Object other) =>
      other is VrPanelRect &&
      other.id == id &&
      other.atlasRect == atlasRect &&
      other.viewportRect == viewportRect;

  @override
  int get hashCode => Object.hash(id, atlasRect, viewportRect);
}

/// Maps between the fixed logical atlas and the widget's actual viewport.
///
/// The viewport rects use Flutter logical pixels. A native compositor that reads
/// physical pixels must multiply them by the device pixel ratio.
@immutable
class VrAtlasTransform {
  const VrAtlasTransform._({
    required this.viewportSize,
    required this.atlasSize,
    required this.scale,
    required this.origin,
  });

  factory VrAtlasTransform.fromViewportSize(
    Size viewportSize, {
    Size atlasSize = const Size(
      VrSpatialWorkspace.atlasWidth,
      VrSpatialWorkspace.atlasHeight,
    ),
  }) {
    if (!viewportSize.width.isFinite ||
        !viewportSize.height.isFinite ||
        viewportSize.width <= 0 ||
        viewportSize.height <= 0) {
      throw ArgumentError.value(viewportSize, 'viewportSize');
    }
    if (!atlasSize.width.isFinite ||
        !atlasSize.height.isFinite ||
        atlasSize.width <= 0 ||
        atlasSize.height <= 0) {
      throw ArgumentError.value(atlasSize, 'atlasSize');
    }

    final scale = math.min(
      viewportSize.width / atlasSize.width,
      viewportSize.height / atlasSize.height,
    ).toDouble();
    return VrAtlasTransform._(
      viewportSize: viewportSize,
      atlasSize: atlasSize,
      scale: scale,
      origin: Offset(
        (viewportSize.width - atlasSize.width * scale) / 2,
        (viewportSize.height - atlasSize.height * scale) / 2,
      ),
    );
  }

  final Size viewportSize;
  final Size atlasSize;
  final double scale;
  final Offset origin;

  Offset atlasPointToViewport(Offset point) =>
      Offset(origin.dx + point.dx * scale, origin.dy + point.dy * scale);

  Offset viewportPointToAtlas(Offset point) => Offset(
        (point.dx - origin.dx) / scale,
        (point.dy - origin.dy) / scale,
      );

  Rect atlasRectToViewport(Rect rect) => Rect.fromLTRB(
        origin.dx + rect.left * scale,
        origin.dy + rect.top * scale,
        origin.dx + rect.right * scale,
        origin.dy + rect.bottom * scale,
      );

  Rect viewportRectToAtlas(Rect rect) => Rect.fromLTRB(
        (rect.left - origin.dx) / scale,
        (rect.top - origin.dy) / scale,
        (rect.right - origin.dx) / scale,
        (rect.bottom - origin.dy) / scale,
      );
}

typedef VrVisiblePanelRectsChanged = ValueChanged<List<VrPanelRect>>;

/// Flutter composition atlas for the native Cardboard compositor.
///
/// This widget only lays out independent, transparent screen-space panels. It does not
/// initialize Cardboard, render stereo views, or claim that VR output is connected.
/// The Android host must crop each reported panel rectangle and render it on its own
/// Cardboard plane.
class VrSpatialWorkspace extends StatefulWidget {
  const VrSpatialWorkspace({
    required this.home,
    required this.video,
    required this.details,
    required this.comments,
    required this.controls,
    required this.dock,
    required this.hasVideo,
    required this.cinemaMode,
    this.onVisiblePanelRectsChanged,
    super.key,
  });

  static const double atlasWidth = 1440;
  static const double atlasHeight = 900;

  static const Rect mainWindow = Rect.fromLTRB(345, 20, 1095, 485);
  static const Rect leftWindow = Rect.fromLTRB(5, 20, 325, 645);
  static const Rect rightWindow = Rect.fromLTRB(1115, 20, 1435, 645);
  static const Rect controlsWindow = Rect.fromLTRB(345, 505, 1095, 650);
  static const Rect dockWindow = Rect.fromLTRB(345, 675, 1095, 755);

  static const Rect cinemaMainWindow = Rect.fromLTRB(155, 10, 1285, 645);
  static const Rect cinemaControlsWindow = Rect.fromLTRB(155, 675, 1285, 855);

  static const Map<VrPanelId, Rect> regularAtlasRects = {
    VrPanelId.main: mainWindow,
    VrPanelId.details: leftWindow,
    VrPanelId.comments: rightWindow,
    VrPanelId.controls: controlsWindow,
    VrPanelId.dock: dockWindow,
  };

  static const Map<VrPanelId, Rect> cinemaAtlasRects = {
    VrPanelId.main: cinemaMainWindow,
    VrPanelId.controls: cinemaControlsWindow,
  };

  /// Returns null when the panel is hidden in the requested layout.
  static Rect? atlasRectFor(VrPanelId id, {required bool cinemaMode}) =>
      (cinemaMode ? cinemaAtlasRects : regularAtlasRects)[id];

  final Widget home;
  final Widget video;
  final Widget details;
  final Widget comments;
  final Widget controls;
  final Widget dock;
  final bool hasVideo;
  final bool cinemaMode;
  final VrVisiblePanelRectsChanged? onVisiblePanelRectsChanged;

  @override
  State<VrSpatialWorkspace> createState() => _VrSpatialWorkspaceState();
}

class _VrSpatialWorkspaceState extends State<VrSpatialWorkspace> {
  bool _reportScheduled = false;
  VrVisiblePanelRectsChanged? _pendingReporter;
  List<VrPanelRect> _pendingRects = const [];
  VrVisiblePanelRectsChanged? _lastReporter;
  List<VrPanelRect> _lastReportedRects = const [];

  @override
  Widget build(BuildContext context) {
    final effectiveCinema = widget.hasVideo && widget.cinemaMode;
    final logicalAtlas = SizedBox(
      width: VrSpatialWorkspace.atlasWidth,
      height: VrSpatialWorkspace.atlasHeight,
      child: Theme(
        data: buildVrTheme(Theme.of(context)),
        child: Builder(
          builder: (context) => Stack(
            fit: StackFit.expand,
            children: [
              _place(
                rect: effectiveCinema ? VrSpatialWorkspace.cinemaMainWindow : VrSpatialWorkspace.mainWindow,
                child: _panel(
                  context,
                  kind: _PanelKind.main,
                  child: widget.hasVideo ? widget.video : widget.home,
                ),
              ),
              _place(
                rect: effectiveCinema
                    ? VrSpatialWorkspace.cinemaControlsWindow
                    : VrSpatialWorkspace.controlsWindow,
                child: _panel(
                  context,
                  kind: _PanelKind.controls,
                  child: widget.controls,
                ),
              ),
              if (!effectiveCinema) ...[
                _place(
                  rect: VrSpatialWorkspace.leftWindow,
                  child: _panel(
                    context,
                    kind: _PanelKind.side,
                    child: widget.details,
                  ),
                ),
                _place(
                  rect: VrSpatialWorkspace.rightWindow,
                  child: _panel(
                    context,
                    kind: _PanelKind.side,
                    child: widget.comments,
                  ),
                ),
                _place(
                  rect: VrSpatialWorkspace.dockWindow,
                  child: _panel(
                    context,
                    kind: _PanelKind.dock,
                    child: widget.dock,
                  ),
                ),
              ],
            ],
          ),
        ),
      ),
    );

    return LayoutBuilder(
      builder: (context, constraints) {
        final availableWidth = constraints.maxWidth;
        final availableHeight = constraints.maxHeight;
        if (!availableWidth.isFinite || !availableHeight.isFinite) {
          final transform = VrAtlasTransform.fromViewportSize(
            const Size(VrSpatialWorkspace.atlasWidth, VrSpatialWorkspace.atlasHeight),
          );
          _queuePanelRectReport(
            _visiblePanelRects(transform, effectiveCinema),
          );
          return Center(child: logicalAtlas);
        }
        final scale = math.min(
          availableWidth / VrSpatialWorkspace.atlasWidth,
          availableHeight / VrSpatialWorkspace.atlasHeight,
        ).toDouble();
        if (scale <= 0) {
          _queuePanelRectReport(const []);
          return const SizedBox.shrink();
        }
        final transform = VrAtlasTransform.fromViewportSize(
          Size(availableWidth, availableHeight),
        );
        _queuePanelRectReport(_visiblePanelRects(transform, effectiveCinema));
        return Center(
          child: SizedBox(
            width: VrSpatialWorkspace.atlasWidth * scale,
            height: VrSpatialWorkspace.atlasHeight * scale,
            child: FittedBox(
              fit: BoxFit.fill,
              alignment: Alignment.topLeft,
              child: logicalAtlas,
            ),
          ),
        );
      },
    );
  }

  List<VrPanelRect> _visiblePanelRects(
    VrAtlasTransform transform,
    bool cinemaMode,
  ) {
    final visibleIds = cinemaMode
        ? const [VrPanelId.main, VrPanelId.controls]
        : VrPanelId.values;
    final viewportBounds = Offset.zero & transform.viewportSize;
    final panels = <VrPanelRect>[];
    for (final id in visibleIds) {
      final atlasRect = VrSpatialWorkspace.atlasRectFor(
        id,
        cinemaMode: cinemaMode,
      );
      if (atlasRect == null) continue;
      final visibleViewportRect =
          transform.atlasRectToViewport(atlasRect).intersect(viewportBounds);
      if (visibleViewportRect.isEmpty) continue;
      panels.add(
        VrPanelRect(
          id: id,
          atlasRect: atlasRect,
          viewportRect: visibleViewportRect,
        ),
      );
    }
    return panels;
  }

  void _queuePanelRectReport(List<VrPanelRect> rects) {
    final reporter = widget.onVisiblePanelRectsChanged;
    if (reporter == null) return;
    _pendingReporter = reporter;
    _pendingRects = List.unmodifiable(rects);
    if (_reportScheduled) return;
    _reportScheduled = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _reportScheduled = false;
      if (!mounted) return;
      final callback = _pendingReporter;
      final latestRects = _pendingRects;
      if (callback == null ||
          (identical(callback, _lastReporter) &&
              listEquals(latestRects, _lastReportedRects))) {
        return;
      }
      _lastReporter = callback;
      _lastReportedRects = latestRects;
      callback(latestRects);
    });
  }

  Widget _place({required Rect rect, required Widget child}) {
    return Positioned.fromRect(rect: rect, child: child);
  }

  Widget _panel(
    BuildContext context, {
    required _PanelKind kind,
    required Widget child,
  }) {
    final scheme = Theme.of(context).colorScheme;
    final radius = switch (kind) {
      _PanelKind.main => 24.0,
      _PanelKind.controls => 22.0,
      _PanelKind.side => 22.0,
      _PanelKind.dock => 24.0,
    };
    final isMain = kind == _PanelKind.main;
    return Material(
      color: isMain ? const Color(0xFF080B10) : scheme.surfaceContainerLow,
      surfaceTintColor: Colors.transparent,
      elevation: kind == _PanelKind.dock ? 12 : 8,
      shadowColor: Colors.black.withValues(alpha: 0.36),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(radius),
        side: BorderSide(
          color: scheme.outlineVariant.withValues(alpha: 0.62),
          width: 1,
        ),
      ),
      clipBehavior: Clip.antiAlias,
      child: DecoratedBox(
        decoration: BoxDecoration(
          gradient: isMain
              ? null
              : const LinearGradient(
                  begin: Alignment.topLeft,
                  end: Alignment.bottomRight,
                  colors: [
                    Color(0xFF1B2532),
                    Color(0xFF111821),
                  ],
                ),
        ),
        child: child,
      ),
    );
  }
}

enum _PanelKind { main, side, controls, dock }
