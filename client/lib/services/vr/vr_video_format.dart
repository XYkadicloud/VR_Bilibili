import 'package:flutter/foundation.dart';

/// Projection is applied to the original decoded frame by the Cardboard renderer.
enum VrVideoProjection {
  flat('CINEMA', '平面'),
  panorama180('PANORAMA_180', '180° 全景'),
  panorama360('PANORAMA_360', '360° 全景');

  const VrVideoProjection(this.nativeValue, this.label);
  final String nativeValue;
  final String label;
}

enum VrVideoStereoLayout {
  mono('MONO', '单眼'),
  sideBySide('SIDE_BY_SIDE', '左右双眼 SBS'),
  topBottom('TOP_BOTTOM', '上下双眼 TB');

  const VrVideoStereoLayout(this.nativeValue, this.label);
  final String nativeValue;
  final String label;
}

@immutable
class VrVideoFormat {
  const VrVideoFormat({
    this.projection = VrVideoProjection.flat,
    this.stereoLayout = VrVideoStereoLayout.mono,
  });

  final VrVideoProjection projection;
  final VrVideoStereoLayout stereoLayout;

  VrVideoFormat copyWith({
    VrVideoProjection? projection,
    VrVideoStereoLayout? stereoLayout,
  }) => VrVideoFormat(
    projection: projection ?? this.projection,
    stereoLayout: stereoLayout ?? this.stereoLayout,
  );

  Map<String, String> toNative() => {
    'projection': projection.nativeValue,
    'stereoLayout': stereoLayout.nativeValue,
  };

  @override
  bool operator ==(Object other) => other is VrVideoFormat &&
      projection == other.projection && stereoLayout == other.stereoLayout;

  @override
  int get hashCode => Object.hash(projection, stereoLayout);
}
