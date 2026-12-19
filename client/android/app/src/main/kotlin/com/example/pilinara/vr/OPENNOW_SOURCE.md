# OpenNOW-VR attribution

Cardboard rendering code in this package reuses and adapts portions of OpenNOW-VR, licensed under
MIT. The source was pinned to commit `608d3803218e2a7dba6f6d691ea498e889d6381e` of
`https://github.com/XYkadicloud/OpenNOW-VR`.

The copied or adapted math, GLES, and Cardboard rendering files are `Theater.kt`, `SpatialPanel.kt`,
`VrHeadPose.kt`, `VrMatrix4.kt`, and `VrGlProgram.kt`. Their source headers retain the attribution.
`OPENNOW_LICENSE.txt` contains the original license text.

`VrNavigation.kt` and `VrKeys.kt` also contain the OpenNOW-VR r11 input ownership, release de-duplication,
dead-zone, hat-axis, and key-code reference. They are marked MIT in their source headers. Their exact
relationship to the pinned commit above has not been independently verified, so this document does not
assign those two files to commit `608d380…`.

`CardboardVrHost.kt` is the PiliBabel integration layer. It captures the Flutter UI `SurfaceView`
for the atlas windows. `CardboardVideoOutput.kt` separately creates JNI global references to
Theater's OES output Surface for the local `CardboardVideoController` in Dart. That controller
adapts the pinned media-kit Android output lifecycle, so it owns both the ordinary Flutter texture
and the Cardboard output instead of competing with a second controller over mpv's `wid`.
The source now connects flat, 180/360, SBS, and TB projection paths. None has been compiled or
verified on a device. Surface changes may rebuild mpv's video output and cause a seek or brief gap.
The controller waits for decoded video dimensions before sizing and attaching an output.
It acknowledges detachment before native release and retains old global references and Surface
wrappers for the upstream media-kit 5-second disposal grace period. This timing still requires
device verification. `sessionEpoch` panel values lower than the latest accepted epoch are rejected.

The media-kit JNI helper contract and Dart controller lifecycle reference are pinned to
`Starfallan/media-kit` commit `34610dafebdd20550dacb41c98a99fd06949f9c7`.
The adapted Dart controller and full MIT license are under `lib/services/vr/`.

The host previously had an `AccessibilityNodeInfo.performAction` experiment. That direct call has no
reliable framework accessibility connection for these Flutter nodes. The current code maps a hit point
back to Flutter coordinates and dispatches a synthetic touch sequence instead. This path is uncompiled
and unverified on MuMu and on a physical phone.
