import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' show FontFeature;

import 'package:flutter/material.dart';
import 'package:get/get.dart';
import 'package:PiliPlus/plugin/pl_player/controller.dart';

/// Large, gaze-friendly transport controls that operate the existing PiliBabel player.
class VrPlaybackControls extends StatefulWidget {
  const VrPlaybackControls({
    required this.controller,
    required this.cinemaMode,
    required this.onToggleCinema,
    required this.onRecenter,
    required this.onExitVr,
    this.onPreviousVideo,
    this.onNextVideo,
    this.isSwitchingVideo = false,
    super.key,
  });

  final PlPlayerController controller;
  final bool cinemaMode;
  final VoidCallback onToggleCinema;
  final VoidCallback onRecenter;
  final VoidCallback onExitVr;
  final VoidCallback? onPreviousVideo;
  final VoidCallback? onNextVideo;
  final bool isSwitchingVideo;

  @override
  State<VrPlaybackControls> createState() => _VrPlaybackControlsState();
}

class _VrPlaybackControlsState extends State<VrPlaybackControls> {
  double? _dragPosition;

  @override
  Widget build(BuildContext context) {
    final controller = widget.controller;
    final scheme = Theme.of(context).colorScheme;
    return LayoutBuilder(
      builder: (context, constraints) {
        final compact = constraints.maxWidth < 850;
        final buttonExtent = compact ? 48.0 : 52.0;
        final buttonInset = compact ? 1.0 : 3.0;
        final cinemaButtonWidth = compact ? 98.0 : 116.0;
        final timeStyle = Theme.of(context).textTheme.labelLarge?.copyWith(
          fontSize: compact ? 12 : 14,
          color: scheme.onSurfaceVariant,
          fontFeatures: const [FontFeature.tabularFigures()],
        );

        return Padding(
          padding: EdgeInsets.symmetric(
            horizontal: compact ? 12 : 16,
            vertical: compact ? 6 : 8,
          ),
          child: Obx(() {
            final durationMs = _knownDurationMs(controller);
            final positionMs = controller.isSeeking.value
                ? controller.seekPosition.value * 1000
                : controller.position.value * 1000;
            final sliderMax = (durationMs ?? 1).toDouble();
            final sliderValue = durationMs == null
                ? 0.0
                : (_dragPosition ?? positionMs.toDouble())
                    .clamp(0, sliderMax)
                    .toDouble();
            final isPlaying = controller.playerStatus.value.isPlaying;
            final cinemaLabel = widget.cinemaMode ? '退出影院' : '全屏影院';
            final formattedPosition = _formatTime(
              durationMs == null ? math.max(0, positionMs) : sliderValue.round(),
            );
            final formattedDuration = durationMs == null
                ? '未知时长'
                : _formatTime(durationMs);

            return Column(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                SliderTheme(
                  data: SliderTheme.of(context).copyWith(
                    trackHeight: compact ? 4 : 5,
                    thumbShape: RoundSliderThumbShape(
                      enabledThumbRadius: compact ? 8 : 9,
                    ),
                    overlayShape: RoundSliderOverlayShape(
                      overlayRadius: compact ? 18 : 20,
                    ),
                    activeTrackColor: const Color(0xFFFB7299),
                    thumbColor: const Color(0xFFFB7299),
                  ),
                  child: Semantics(
                    label: '视频播放进度',
                    child: Slider(
                      value: sliderValue,
                      min: 0,
                      max: sliderMax,
                      semanticFormatterCallback: (value) =>
                          '${_formatTime(value.round())} / $formattedDuration',
                      onChanged: durationMs == null || widget.isSwitchingVideo
                          ? null
                          : (value) => setState(() => _dragPosition = value),
                      onChangeEnd: durationMs == null || widget.isSwitchingVideo
                          ? null
                          : (value) {
                              setState(() => _dragPosition = null);
                              final latestDurationMs =
                                  _knownDurationMs(controller);
                              if (latestDurationMs == null) return;
                              unawaited(
                                controller.seekTo(
                                  Duration(
                                    milliseconds: _clampSeekPosition(
                                      value.round(),
                                      latestDurationMs,
                                    ),
                                  ),
                                ),
                              );
                            },
                    ),
                  ),
                ),
                Row(
                  children: [
                    if (!widget.cinemaMode)
                      _ControlButton(
                        tooltip: '上一条视频',
                        icon: Icons.skip_previous_rounded,
                        extent: buttonExtent,
                        inset: buttonInset,
                        onPressed: widget.isSwitchingVideo
                            ? null
                            : widget.onPreviousVideo,
                      ),
                    _ControlButton(
                      tooltip: '快退 10 秒',
                      icon: Icons.replay_10_rounded,
                      extent: buttonExtent,
                      inset: buttonInset,
                      onPressed: widget.isSwitchingVideo
                          ? null
                          : () => _seekRelative(controller, -10),
                    ),
                    _ControlButton(
                      tooltip: isPlaying ? '暂停' : '播放',
                      icon: isPlaying
                          ? Icons.pause_rounded
                          : Icons.play_arrow_rounded,
                      extent: buttonExtent,
                      inset: buttonInset,
                      emphasized: true,
                      onPressed: widget.isSwitchingVideo
                          ? null
                          : () {
                              if (isPlaying) {
                                unawaited(controller.pause());
                              } else {
                                unawaited(
                                  controller.play(
                                    hideControls: true,
                                    userInitiated: true,
                                  ),
                                );
                              }
                            },
                    ),
                    _ControlButton(
                      tooltip: '快进 10 秒',
                      icon: Icons.forward_10_rounded,
                      extent: buttonExtent,
                      inset: buttonInset,
                      onPressed: widget.isSwitchingVideo
                          ? null
                          : () => _seekRelative(controller, 10),
                    ),
                    if (!widget.cinemaMode)
                      _ControlButton(
                        tooltip: '下一条视频',
                        icon: Icons.skip_next_rounded,
                        extent: buttonExtent,
                        inset: buttonInset,
                        onPressed: widget.isSwitchingVideo
                            ? null
                            : widget.onNextVideo,
                      ),
                    SizedBox(width: compact ? 6 : 10),
                    Flexible(
                      child: Text(
                        widget.isSwitchingVideo
                            ? '正在切换…'
                            : '$formattedPosition / ${durationMs == null ? '--:--' : formattedDuration}',
                        maxLines: 1,
                        softWrap: false,
                        overflow: TextOverflow.ellipsis,
                        style: timeStyle,
                      ),
                    ),
                    const Spacer(),
                    _ControlButton(
                      tooltip: '回正视角',
                      icon: Icons.center_focus_strong_rounded,
                      extent: buttonExtent,
                      inset: buttonInset,
                      onPressed: widget.onRecenter,
                    ),
                    _ControlButton(
                      tooltip: cinemaLabel,
                      icon: widget.cinemaMode
                          ? Icons.fullscreen_exit_rounded
                          : Icons.theaters_rounded,
                      extent: buttonExtent,
                      inset: buttonInset,
                      label: cinemaLabel,
                      labelWidth: cinemaButtonWidth,
                      onPressed: widget.onToggleCinema,
                    ),
                    _ControlButton(
                      tooltip: '退出 VR',
                      icon: Icons.view_in_ar_rounded,
                      extent: buttonExtent,
                      inset: buttonInset,
                      onPressed: widget.onExitVr,
                    ),
                  ],
                ),
              ],
            );
          }),
        );
      },
    );
  }

  void _seekRelative(PlPlayerController controller, int seconds) {
    final durationMs = _knownDurationMs(controller);
    final requested = controller.positionInMilliseconds + seconds * 1000;
    final next = _clampSeekPosition(requested, durationMs);
    unawaited(controller.seekTo(Duration(milliseconds: next)));
  }

  int? _knownDurationMs(PlPlayerController controller) {
    final durationSeconds = controller.duration.value;
    final durationMs = controller.durationInMilliseconds;
    if (durationMs > 0) return durationMs;
    return durationSeconds > 0 ? durationSeconds * 1000 : null;
  }

  int _clampSeekPosition(int milliseconds, int? durationMs) {
    final nonNegative = math.max(0, milliseconds).toInt();
    return durationMs == null
        ? nonNegative
        : math.min(nonNegative, durationMs).toInt();
  }

  String _formatTime(num milliseconds) {
    final totalSeconds = milliseconds ~/ 1000;
    final hours = totalSeconds ~/ 3600;
    final minutes = totalSeconds ~/ 60 % 60;
    final seconds = totalSeconds % 60;
    if (hours > 0) {
      return '$hours:${minutes.toString().padLeft(2, '0')}:${seconds.toString().padLeft(2, '0')}';
    }
    return '${totalSeconds ~/ 60}:${seconds.toString().padLeft(2, '0')}';
  }
}

class _ControlButton extends StatelessWidget {
  const _ControlButton({
    required this.tooltip,
    required this.icon,
    required this.onPressed,
    required this.extent,
    required this.inset,
    this.label,
    this.labelWidth,
    this.emphasized = false,
  });

  final String tooltip;
  final IconData icon;
  final VoidCallback? onPressed;
  final double extent;
  final double inset;
  final String? label;
  final double? labelWidth;
  final bool emphasized;

  @override
  Widget build(BuildContext context) {
    final foreground = onPressed == null
        ? Theme.of(context).colorScheme.onSurface.withValues(alpha: 0.38)
        : emphasized
            ? const Color(0xFFFFA9C0)
            : Theme.of(context).colorScheme.onSecondaryContainer;
    final background = emphasized
        ? const Color(0xFFFB7299).withValues(alpha: 0.22)
        : Theme.of(context).colorScheme.secondaryContainer;
    final shape = RoundedRectangleBorder(
      borderRadius: BorderRadius.circular(15),
    );
    final labelText = label;
    final content = labelText == null
        ? Icon(icon, size: emphasized ? 25 : 21, color: foreground)
        : Row(
            mainAxisAlignment: MainAxisAlignment.center,
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(icon, size: 19, color: foreground),
              const SizedBox(width: 5),
              Flexible(
                child: Text(
                  labelText,
                  maxLines: 1,
                  softWrap: false,
                  overflow: TextOverflow.ellipsis,
                  style: Theme.of(context).textTheme.labelMedium?.copyWith(
                        color: foreground,
                        fontWeight: FontWeight.w600,
                      ),
                ),
              ),
            ],
          );

    final style = IconButton.styleFrom(
      backgroundColor: background,
      foregroundColor: foreground,
      padding: const EdgeInsets.symmetric(horizontal: 8),
      minimumSize: Size.zero,
      shape: shape,
      tapTargetSize: MaterialTapTargetSize.shrinkWrap,
    );
    return Padding(
      padding: EdgeInsets.symmetric(horizontal: inset),
      child: Tooltip(
        message: tooltip,
        child: SizedBox(
          width: labelWidth ?? extent,
          height: extent,
          child: labelText == null
              ? IconButton.filledTonal(
                  tooltip: tooltip,
                  onPressed: onPressed,
                  style: style,
                  icon: content,
                )
              : FilledButton.tonal(
                  onPressed: onPressed,
                  style: style,
                  child: content,
                ),
        ),
      ),
    );
  }
}
