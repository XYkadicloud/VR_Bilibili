import 'dart:async' show Future, unawaited;

import 'package:PiliPlus/pages/common/publish/publish_route.dart';
import 'package:PiliPlus/pages/vr/vr_spatial_workspace.dart';
import 'package:PiliPlus/pages/vr/vr_theme.dart';
import 'package:PiliPlus/services/vr/cardboard_vr_service.dart';
import 'package:flutter/material.dart';
import 'package:get/get.dart';

/// Presents an existing Flutter action panel in the Cardboard main window.
///
/// The route stays on Get's root Navigator so existing `Get.back()` calls and returned
/// values keep their usual meaning. Its transparent modal barrier blocks the underlying
/// app while the compositor samples the bounded content from the main atlas crop.
abstract final class VrModalRoute {
  static bool get isActive => CardboardVrService.instance.isActive.value;

  static Future<T?> show<T>(
    BuildContext context, {
    required WidgetBuilder builder,
    ScrollController? scrollController,
    bool barrierDismissible = false,
    bool allowGazeDwell = true,
  }) {
    final navigator = Get.key.currentState;
    if (navigator == null) return Future<T?>.value();
    return _push<T>(
      navigator,
      builder: builder,
      scrollController: scrollController,
      barrierDismissible: barrierDismissible,
      allowGazeDwell: allowGazeDwell,
    );
  }

  static Future<T?> showRoot<T>({
    required WidgetBuilder builder,
    ScrollController? scrollController,
    bool barrierDismissible = false,
    bool allowGazeDwell = true,
  }) {
    final navigator = Get.key.currentState;
    if (navigator == null) return Future<T?>.value();
    return _push<T>(
      navigator,
      builder: builder,
      scrollController: scrollController,
      barrierDismissible: barrierDismissible,
      allowGazeDwell: allowGazeDwell,
    );
  }

  static Future<T?> _push<T>(
    NavigatorState navigator, {
    required WidgetBuilder builder,
    required bool barrierDismissible,
    ScrollController? scrollController,
    required bool allowGazeDwell,
  }) async {
    final owner = Object();
    late final PublishRoute<T> route;
    final actions = <String, VrSpatialAction>{
      'back': () async {
        if (route.isCurrent) await navigator.maybePop();
      },
    };
    if (scrollController != null) {
      actions['scrollDiscussionUp'] = () => _scroll(scrollController, false);
      actions['scrollDiscussionDown'] = () => _scroll(scrollController, true);
    }

    final vrService = CardboardVrService.instance;
    route = PublishRoute<T>(
      barrierDismissible: barrierDismissible,
      barrierLabel: '关闭 VR 操作窗口',
      barrierColor: Colors.transparent,
      transitionDuration: const Duration(milliseconds: 180),
      transitionBuilder: (context, animation, secondaryAnimation, child) =>
          FadeTransition(opacity: animation, child: child),
      pageBuilder: (context, animation, secondaryAnimation) =>
          _VrModalPage(builder: builder),
      settings: RouteSettings(arguments: Get.arguments),
    );
    vrService.registerModal(
      owner,
      actions,
      allowGazeDwell: allowGazeDwell,
    );
    var pushed = false;
    try {
      final result = navigator.push<T>(route);
      pushed = true;
      return await result;
    } finally {
      // Keep the barrier and input policy until the outgoing content is removed.
      // Callers can then safely dispose a controller after this future completes.
      if (pushed) await route.completed;
      vrService.unregisterModal(owner);
    }
  }

  static void _scroll(ScrollController controller, bool down) {
    if (!controller.hasClients) return;
    final position = controller.position;
    final target = (position.pixels +
            (down ? position.viewportDimension : -position.viewportDimension))
        .clamp(0.0, position.maxScrollExtent)
        .toDouble();
    unawaited(
      controller.animateTo(
        target,
        duration: const Duration(milliseconds: 220),
        curve: Curves.easeOutCubic,
      ),
    );
  }
}

class _VrModalPage extends StatelessWidget {
  const _VrModalPage({required this.builder});

  final WidgetBuilder builder;

  @override
  Widget build(BuildContext context) {
    final service = CardboardVrService.instance;
    return LayoutBuilder(
      builder: (context, constraints) {
        if (!constraints.hasBoundedWidth || !constraints.hasBoundedHeight) {
          return const SizedBox.shrink();
        }
        final transform = VrAtlasTransform.fromViewportSize(
          Size(constraints.maxWidth, constraints.maxHeight),
        );
        final atlasRect = VrSpatialWorkspace.atlasRectFor(
          VrPanelId.main,
          cinemaMode: service.cinemaMode.value,
        );
        if (atlasRect == null) return const SizedBox.shrink();
        final windowRect = transform.atlasRectToViewport(atlasRect);
        final sourceMediaQuery = MediaQuery.of(context);
        final windowMediaQuery = sourceMediaQuery.copyWith(
          size: atlasRect.size,
          padding: EdgeInsets.zero,
          viewPadding: EdgeInsets.zero,
          viewInsets: EdgeInsets.zero,
        );
        final theme = buildVrTheme(Theme.of(context));
        final scheme = theme.colorScheme;

        return Stack(
          children: [
            Positioned.fromRect(
              rect: windowRect,
              child: FittedBox(
                fit: BoxFit.fill,
                child: SizedBox(
                  width: atlasRect.width,
                  height: atlasRect.height,
                  child: MediaQuery(
                    data: windowMediaQuery,
                    child: Theme(
                      data: theme,
                      child: Material(
                        color: scheme.surface,
                        elevation: 14,
                        shadowColor: Colors.black.withValues(alpha: 0.42),
                        shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(24),
                          side: BorderSide(
                            color: scheme.outlineVariant.withValues(alpha: 0.8),
                          ),
                        ),
                        clipBehavior: Clip.antiAlias,
                        child: Builder(builder: builder),
                      ),
                    ),
                  ),
                ),
              ),
            ),
          ],
        );
      },
    );
  }
}
