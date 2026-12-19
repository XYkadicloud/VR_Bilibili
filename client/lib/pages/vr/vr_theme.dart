import 'package:flutter/material.dart';

/// Shared colors and Material defaults for the spatial workspace and its action windows.
ThemeData buildVrTheme(ThemeData base) {
  final scheme = ColorScheme.fromSeed(
    seedColor: const Color(0xFFFB7299),
    brightness: Brightness.dark,
  ).copyWith(
    surface: const Color(0xFF151B25),
    surfaceContainerLowest: const Color(0xFF0B1018),
    surfaceContainerLow: const Color(0xFF111821),
    surfaceContainer: const Color(0xFF1A222E),
    surfaceContainerHigh: const Color(0xFF202A37),
    outlineVariant: const Color(0xFF3B4655),
  );
  return base.copyWith(
    brightness: Brightness.dark,
    useMaterial3: true,
    colorScheme: scheme,
    scaffoldBackgroundColor: Colors.transparent,
    visualDensity: VisualDensity.standard,
    textTheme: base.textTheme.apply(
      bodyColor: scheme.onSurface,
      displayColor: scheme.onSurface,
    ),
  );
}
