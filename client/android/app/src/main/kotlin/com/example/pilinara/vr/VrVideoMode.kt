package com.example.pilinara.vr

/** Projection used for the video image in the Cardboard scene. */
enum class VideoProjection {
    /** A flat screen in the virtual cinema. */
    CINEMA,
    /** Equirectangular video covering the forward 180 degrees. */
    PANORAMA_180,
    /** Equirectangular video covering the full 360 degrees. */
    PANORAMA_360,
}

/** Pixel packing in a stereoscopic source video. */
enum class VideoStereoLayout {
    /** The complete frame is shown to both eyes. */
    MONO,
    /** Left eye in the left half and right eye in the right half. */
    SIDE_BY_SIDE,
    /** Left eye in the upper half and right eye in the lower half. */
    TOP_BOTTOM,
}

/** Backdrop rendered behind a flat cinema screen. */
enum class TheaterEnvironment {
    /** A dim, procedural cinema room with a curved wall, floor, ceiling and aisle lights. */
    VIRTUAL_CINEMA,
    /** A plain dark background. */
    BLACK,
}

internal data class RenderVideoMode(
    val projection: VideoProjection = VideoProjection.CINEMA,
    val stereoLayout: VideoStereoLayout = VideoStereoLayout.MONO,
)
