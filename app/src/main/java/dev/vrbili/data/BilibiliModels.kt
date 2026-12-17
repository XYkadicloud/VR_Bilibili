package dev.vrbili.data

import java.util.Locale

/** Public video metadata returned by Bilibili's web API. */
data class VideoCard(
    val bvid: String,
    val title: String,
    val coverUrl: String,
    val author: String,
    val authorMid: Long,
    val views: Long,
    val danmakuCount: Long,
    val durationSeconds: Int,
    val publishedAtSeconds: Long,
    val description: String = "",
    val aid: Long = 0L,
    val cid: Long = 0L,
) {
    val durationLabel: String
        get() = durationSeconds.toClockLabel()

    val viewsLabel: String
        get() = views.toCompactCount()
}

/** Timed text with an opaque Android ARGB color. */
data class Danmaku(val timeMs: Long, val text: String, val color: Int)

data class VideoComment(
    val rpid: Long,
    val author: String,
    val avatarUrl: String,
    val message: String,
    val likes: Long,
    val publishedAtSeconds: Long,
)

data class VideoPage(
    val page: Int,
    val cid: Long,
    val partTitle: String,
    val durationSeconds: Int,
)

data class VideoDetail(
    val video: VideoCard,
    val pages: List<VideoPage>,
    val description: String,
)

/** A muxed DURL segment or a DASH video with a companion audio URL. */
data class PlaySource(
    val url: String,
    val backupUrls: List<String>,
    val quality: Int,
    val qualityLabel: String,
    val format: String,
    val mimeType: String,
    val durationMilliseconds: Long,
    val headers: Map<String, String> = emptyMap(),
    val audioUrl: String? = null,
)

class BilibiliApiException(
    message: String,
    val apiCode: Int? = null,
    cause: Throwable? = null,
) : Exception(message, cause)

internal fun Int.toClockLabel(): String {
    val safeSeconds = coerceAtLeast(0)
    val hours = safeSeconds / 3600
    val minutes = (safeSeconds % 3600) / 60
    val seconds = safeSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

internal fun Long.toCompactCount(): String = when {
    this >= 100_000_000L -> "%.1f".format(Locale.ROOT, this / 100_000_000.0).removeSuffix(".0") + "亿"
    this >= 10_000L -> "%.1f".format(Locale.ROOT, this / 10_000.0).removeSuffix(".0") + "万"
    else -> toString()
}
