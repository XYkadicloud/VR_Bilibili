# Android video output reuse

`cardboard_video_controller.dart` adapts the Android controller from
[Starfallan/media-kit](https://github.com/Starfallan/media-kit) commit
`34610dafebdd20550dacb41c98a99fd06949f9c7`.

The original files are

- `media_kit_video/lib/src/video_controller/android_video_controller/real.dart`
- `media_kit_video/android/src/main/java/com/alexmercerind/media_kit_video/VideoOutput.java`

The source is MIT licensed. The full license is in `MEDIA_KIT_LICENSE.txt`.
The local controller retains media-kit's Flutter texture output for ordinary Android playback.
It also manages Cardboard output through the separate `PiliNara/CardboardVideo` channel.
Its single set of load, unload, and video-size listeners controls mpv's `wid` to avoid competing
with an additional AndroidVideoController.

Native JNI global-reference creation uses the existing media-kit Android helper through its
documented upstream reflection pattern. It introduces no new library or native dependency.

The output path is source implementation only. It has not been compiled, run, or verified on
Android. Outstanding verification includes playback on real ARM64 phones and x86_64 MuMu,
enter/exit during video loading or pause, context loss, rotation, media changes, subtitles,
danmaku, and per-eye source orientation for 180/360, SBS, and TB media.

The renderer currently keys nearly black Flutter pixels out of the video rectangle while
retaining brighter player overlays. This can remove pure-black text outlines. A Flutter black
placeholder must replace the old texture content while native video output is active.

Changing the output Surface can reinitialize mpv's video output and may cause a seek or brief
gap. Old producer wrappers are kept for five seconds after acknowledged detachment, matching
media-kit's disposal grace period. This timing is a compatibility choice, not a measured guarantee.
