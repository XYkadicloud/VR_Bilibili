import 'dart:async';

import 'package:PiliPlus/services/vr/cardboard_video_controller.dart';
import 'package:PiliPlus/services/vr/cardboard_vr_service.dart';
import 'package:PiliPlus/services/vr/vr_video_format.dart';
import 'package:flutter/material.dart';

/// Inline options stay inside the captured side window in Cardboard mode.
class VrVideoFormatPanel extends StatefulWidget {
  const VrVideoFormatPanel({
    required this.controller,
    this.scrollController,
    super.key,
  });

  final CardboardVideoController controller;
  final ScrollController? scrollController;

  @override
  State<VrVideoFormatPanel> createState() => _VrVideoFormatPanelState();
}

class _VrVideoFormatPanelState extends State<VrVideoFormatPanel> {
  final _ownedScrollController = ScrollController();
  VrVideoFormat? _pending;
  String? _operationError;

  @override
  void dispose() {
    _ownedScrollController.dispose();
    super.dispose();
  }

  @override
  void didUpdateWidget(covariant VrVideoFormatPanel oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (!identical(oldWidget.controller, widget.controller)) {
      _pending = null;
      _operationError = null;
    }
  }

  Future<void> _setFormat(VrVideoFormat value) async {
    if (_pending != null || value == widget.controller.format.value) return;
    final controller = widget.controller;
    setState(() {
      _pending = value;
      _operationError = null;
    });
    try {
      await CardboardVrService.instance.blockPendingGaze();
      if (!mounted || !identical(controller, widget.controller)) return;
      await controller.setFormat(value);
    } catch (_) {
      if (mounted && identical(controller, widget.controller)) {
        setState(() => _operationError = '格式切换失败，请稍后再试。');
      }
    } finally {
      if (mounted && identical(controller, widget.controller)) {
        setState(() => _pending = null);
      }
      if (CardboardVrService.instance.isActive.value) {
        await CardboardVrService.instance.blockPendingGaze();
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final controller = widget.controller;
    return AnimatedBuilder(
      animation: Listenable.merge([
        controller.format,
        controller.nativeVideoActive,
        controller.outputError,
      ]),
      builder: (context, _) {
        // Selection follows only the format accepted by the native controller.
        final format = controller.format.value;
        final busy = _pending != null;
        final error = _operationError ?? controller.outputError.value;
        return ListView(
          controller: widget.scrollController ?? _ownedScrollController,
          padding: const EdgeInsets.fromLTRB(14, 10, 14, 22),
          children: [
            Row(
              children: [
                Icon(Icons.view_in_ar_rounded, color: scheme.primary, size: 22),
                const SizedBox(width: 9),
                Expanded(
                  child: Text(
                    '画面格式',
                    style: Theme.of(context).textTheme.titleMedium?.copyWith(
                          fontWeight: FontWeight.w700,
                        ),
                  ),
                ),
                if (busy)
                  const SizedBox.square(
                    dimension: 18,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  ),
              ],
            ),
            const SizedBox(height: 10),
            _OutputStatus(
              active: controller.nativeVideoActive.value,
              pending: busy,
            ),
            if (error != null) ...[
              const SizedBox(height: 10),
              Semantics(
                liveRegion: true,
                child: Container(
                  padding: const EdgeInsets.all(12),
                  decoration: BoxDecoration(
                    color: scheme.errorContainer,
                    borderRadius: BorderRadius.circular(14),
                  ),
                  child: Text(
                    error,
                    style: Theme.of(context).textTheme.bodySmall?.copyWith(
                          color: scheme.onErrorContainer,
                        ),
                  ),
                ),
              ),
            ],
            const SizedBox(height: 20),
            _sectionTitle(context, '投影方式'),
            const SizedBox(height: 8),
            for (final projection in VrVideoProjection.values)
              _FormatOption(
                title: projection.label,
                description: switch (projection) {
                  VrVideoProjection.flat => '普通视频与立体电影，显示在前方幕布',
                  VrVideoProjection.panorama180 => '180° 等距柱状全景，转头查看前方半球',
                  VrVideoProjection.panorama360 => '360° 等距柱状全景，可环顾四周',
                },
                icon: switch (projection) {
                  VrVideoProjection.flat => Icons.crop_landscape_rounded,
                  VrVideoProjection.panorama180 => Icons.panorama_horizontal_rounded,
                  VrVideoProjection.panorama360 => Icons.public_rounded,
                },
                selected: format.projection == projection,
                enabled: !busy,
                onPressed: () => unawaited(
                  _setFormat(format.copyWith(projection: projection)),
                ),
              ),
            const SizedBox(height: 16),
            _sectionTitle(context, '片源的双眼排列'),
            const SizedBox(height: 8),
            for (final layout in VrVideoStereoLayout.values)
              _FormatOption(
                title: layout.label,
                description: switch (layout) {
                  VrVideoStereoLayout.mono => '单幅画面，两只眼观看同一内容',
                  VrVideoStereoLayout.sideBySide => '左半幅给左眼，右半幅给右眼',
                  VrVideoStereoLayout.topBottom => '上半幅给左眼，下半幅给右眼',
                },
                icon: switch (layout) {
                  VrVideoStereoLayout.mono => Icons.crop_square_rounded,
                  VrVideoStereoLayout.sideBySide => Icons.view_column_rounded,
                  VrVideoStereoLayout.topBottom => Icons.table_rows_rounded,
                },
                selected: format.stereoLayout == layout,
                enabled: !busy,
                onPressed: () => unawaited(
                  _setFormat(format.copyWith(stereoLayout: layout)),
                ),
              ),
            const SizedBox(height: 12),
            OutlinedButton.icon(
              onPressed: busy || format == const VrVideoFormat()
                  ? null
                  : () => unawaited(_setFormat(const VrVideoFormat())),
              icon: const Icon(Icons.restart_alt_rounded, size: 20),
              label: const Text('恢复普通视频'),
              style: OutlinedButton.styleFrom(
                minimumSize: const Size.fromHeight(50),
              ),
            ),
          ],
        );
      },
    );
  }

  Widget _sectionTitle(BuildContext context, String text) => Text(
        text,
        style: Theme.of(context).textTheme.labelLarge?.copyWith(
              fontWeight: FontWeight.w700,
            ),
      );
}

class _OutputStatus extends StatelessWidget {
  const _OutputStatus({required this.active, required this.pending});

  final bool active;
  final bool pending;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Semantics(
      liveRegion: true,
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
        decoration: BoxDecoration(
          color: scheme.surfaceContainerHigh,
          borderRadius: BorderRadius.circular(14),
        ),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Icon(
              active ? Icons.vrpano_rounded : Icons.hourglass_empty_rounded,
              size: 18,
              color: active ? scheme.primary : scheme.onSurfaceVariant,
            ),
            const SizedBox(width: 8),
            Expanded(
              child: Text(
                pending
                    ? '正在应用画面格式…'
                    : active
                        ? 'Cardboard 视频输出已连接'
                        : '等待 Cardboard 视频输出连接',
                style: Theme.of(context).textTheme.bodySmall?.copyWith(
                      color: scheme.onSurfaceVariant,
                      height: 1.35,
                    ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _FormatOption extends StatelessWidget {
  const _FormatOption({
    required this.title,
    required this.description,
    required this.icon,
    required this.selected,
    required this.enabled,
    required this.onPressed,
  });

  final String title;
  final String description;
  final IconData icon;
  final bool selected;
  final bool enabled;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.only(bottom: 8),
      child: Semantics(
        selected: selected,
        button: true,
        enabled: enabled,
        child: Material(
          color: selected
              ? scheme.primaryContainer
              : scheme.surfaceContainerHigh,
          borderRadius: BorderRadius.circular(16),
          clipBehavior: Clip.antiAlias,
          child: InkWell(
            onTap: enabled ? onPressed : null,
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 12),
              child: Row(
                children: [
                  Icon(icon, size: 22, color: selected ? scheme.primary : null),
                  const SizedBox(width: 11),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          title,
                          style: Theme.of(context).textTheme.labelLarge?.copyWith(
                                fontWeight: FontWeight.w600,
                              ),
                        ),
                        const SizedBox(height: 3),
                        Text(
                          description,
                          style: Theme.of(context).textTheme.bodySmall?.copyWith(
                                color: scheme.onSurfaceVariant,
                                height: 1.3,
                              ),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(width: 8),
                  Icon(
                    selected ? Icons.check_circle_rounded : Icons.circle_outlined,
                    color: selected ? scheme.primary : scheme.outline,
                    size: 21,
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}
