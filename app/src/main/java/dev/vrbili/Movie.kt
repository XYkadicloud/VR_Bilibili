package dev.vrbili

import android.app.Activity
import android.graphics.Paint
import android.view.Surface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import dev.vrbili.data.Danmaku
import dev.vrbili.data.PlaySource
import dev.vrbili.ui.VrBiliUiState
import dev.vrbili.ui.VrBiliVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** One playback timeline survives surface changes, feed expansion and quality selection. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class Movie(private val activity: Activity, private val vm: BilibiliViewModel) {
    private val context = activity.applicationContext
    private val player = ExoPlayer.Builder(activity).build()
    private var released = false
    private var resumePlayback = false
    private var sources = emptyList<PlaySource>()
    private var routes = IntArray(0)
    private var ratio by mutableFloatStateOf(16f / 9f)
    private var pending by mutableStateOf(false)
    private var errorText by mutableStateOf<String?>(null)
    private var flatView: PlayerView? = null

    var foreground = false
        set(value) {
            field = value
            if (value && resumePlayback && !released) {
                resumePlayback = false
                player.play()
            }
        }

    init {
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val decodedRatio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                    ratio = if (videoSize.unappliedRotationDegrees % 180 != 0) 1f / decodedRatio else decodedRatio
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                pending = playbackState == Player.STATE_BUFFERING
            }

            override fun onPlayerError(error: PlaybackException) {
                val index = player.currentMediaItemIndex
                val part = sources.getOrNull(index) ?: return
                val status = generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
                    .firstOrNull()?.responseCode
                if (status in listOf(401, 403, 412, 429) && part.url.startsWith("https://")) {
                    resumePlayback = false
                    pending = false
                    errorText = "B 站拒绝了视频直连（HTTP $status）"
                    vm.setPlaybackProgress(0f, false)
                } else if (error.errorCode in 2000..2999 && routes[index] < part.backupUrls.size) {
                    routes[index]++
                    prepare(index, player.currentPosition, player.playWhenReady)
                } else {
                    errorText = "播放失败（${error.errorCodeName}），按播放重试"
                }
            }
        })
    }

    private fun segment(part: PlaySource, route: Int): MediaSource {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("VRBilibili Android")
            .setConnectTimeoutMs(12000)
            .setReadTimeoutMs(20000)
            .setDefaultRequestProperties(part.headers)
        val factory = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context, http))
        fun track(url: String) = factory.createMediaSource(MediaItem.fromUri(url))
        val video = track(part.backupUrls.getOrNull(route - 1) ?: part.url)
        val audio = part.audioUrl?.takeIf { it.isNotBlank() } ?: return video
        return MergingMediaSource(true, video, track(audio))
    }

    private fun prepare(index: Int, offset: Long, play: Boolean) {
        errorText = null
        val playlist = sources.mapIndexed { i, part -> segment(part, routes[i]) }
        player.setMediaSources(playlist, index, offset.coerceAtLeast(0))
        player.prepare()
        resumePlayback = play && !foreground
        player.playWhenReady = play && foreground
    }

    @Composable
    fun Bind(session: BilibiliViewModel.PlaybackSession?, state: VrBiliUiState) {
        val items = session?.sources.orEmpty()
        var previous by remember { mutableStateOf<Pair<String, Long>?>(null) }
        val key = session?.let { it.video.id to (it.page?.cid ?: it.video.cid) }
        LaunchedEffect(key, items, session?.error) {
            if (released) return@LaunchedEffect
            val samePart = key == previous && sources.isNotEmpty()
            previous = key
            sources = items
            routes = IntArray(items.size)
            errorText = session?.error
            if (items.isEmpty()) {
                resumePlayback = false
                player.stop()
                player.clearMediaItems()
                vm.setPlaybackProgress(0f, false)
                return@LaunchedEffect
            }
            val index = if (samePart) player.currentMediaItemIndex.coerceIn(items.indices) else 0
            val offset = if (samePart) player.currentPosition else 0L
            prepare(index, offset, !samePart || player.playWhenReady || resumePlayback)
            while (isActive && !released) {
                if (foreground) {
                    val length = duration()
                    vm.setPlaybackProgress(if (length > 0) position().toFloat() / length else 0f, player.isPlaying)
                }
                delay(300)
            }
        }
        LaunchedEffect(state.muted, state.speedLabel) {
            player.volume = if (state.muted) 0f else 1f
            player.setPlaybackSpeed(state.speedLabel.removeSuffix("×").toFloatOrNull() ?: 1f)
        }
    }

    @Composable
    fun Screen(video: VrBiliVideo, modifier: Modifier, session: BilibiliViewModel.PlaybackSession?,
               state: VrBiliUiState, headset: Headset) {
        val selected = session?.takeIf { it.video.id == video.id }
        var area by remember(video.id) { mutableStateOf<Rect?>(null) }
        val aspect = ratio * when (state.stereoLabel) {
            "左右" -> .5f
            "上下" -> 2f
            else -> 1f
        }
        val valid = selected != null && selected.sources.isNotEmpty() && errorText == null
        DisposableEffect(area, aspect, state.isVrMode, valid) {
            val box = area
            if (box != null && !box.isEmpty && state.isVrMode && valid && aspect > 0f) {
                val w = minOf(box.width, box.height * aspect)
                val h = w / aspect
                val x = box.center.x
                val y = box.center.y
                headset.video(Rect(x - w / 2, y - h / 2, x + w / 2, y + h / 2))
            }
            onDispose { headset.video(null) }
        }
        Box(modifier.background(Color.Black).onGloballyPositioned { area = it.boundsInWindow() },
            contentAlignment = Alignment.Center) {
            if (!state.isVrMode && valid) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            setShutterBackgroundColor(android.graphics.Color.BLACK)
                            keepScreenOn = true
                            isFocusable = false
                            flatView = this
                            player = this@Movie.player
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    onReset = null,
                    onRelease = { view ->
                        view.player = null
                        if (flatView === view) flatView = null
                    },
                    update = {}
                )
            }
            val message = selected?.error ?: errorText
            val bv = VideoIds.parse(video.id)
            when {
                message != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(message, Modifier.padding(16.dp), color = Color.White)
                    if (bv != null) {
                        val id = "player-official-web"
                        val open: () -> Unit = {
                            runCatching { activity.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse("https://www.bilibili.com/video/$bv"))) }
                                .onFailure { vm.announce("未找到浏览器或 B 站应用") }
                        }
                        var buttonBounds by remember { mutableStateOf<Rect?>(null) }
                        val latestOpen by rememberUpdatedState(open)
                        DisposableEffect(buttonBounds, id) {
                            headset.target(id, buttonBounds) { latestOpen() }
                            onDispose { headset.target(id, null, null) }
                        }
                        TextButton(onClick = open, modifier = Modifier.onGloballyPositioned { buttonBounds = it.boundsInWindow() }) {
                            Text("在 B 站打开", color = Color(0xFFFF88AF))
                        }
                    }
                }
                !valid || pending -> CircularProgressIndicator(color = Color(0xFFFF77AA))
            }
            if (valid && state.danmakuEnabled && selected != null) {
                Comments(selected.page?.cid ?: selected.video.cid)
            }
        }
    }

    @Composable
    private fun Comments(cid: Long) {
        if (cid <= 0L) return
        var lines by remember(cid) { mutableStateOf(emptyList<Danmaku>()) }
        var now by remember(cid) { mutableLongStateOf(0L) }
        val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { setShadowLayer(3f, 1f, 1f, -0x1000000) } }
        LaunchedEffect(cid) {
            try {
                lines = vm.danmaku(cid).sortedBy { it.timeMs }
                if (lines.isEmpty()) vm.announce("该视频暂无弹幕")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                vm.announce("弹幕加载失败，请稍后重试")
            }
            while (isActive && !released && lines.isNotEmpty()) {
                if (foreground) now = position()
                delay(40)
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val time = now
            if (lines.isEmpty()) return@Canvas
            val i = lines.binarySearchBy(time) { it.timeMs }
            val last = if (i < 0) -i - 2 else i
            paint.textSize = 15.sp.toPx()
            var row = 0
            for (index in last downTo 0) {
                val item = lines[index]
                val elapsed = time - item.timeMs
                if (elapsed > 5500 || row >= 4) break
                paint.color = item.color
                val x = size.width - (size.width + paint.measureText(item.text)) * elapsed / 5500f
                drawContext.canvas.nativeCanvas.drawText(item.text, x, (++row) * paint.textSize * 1.35f, paint)
            }
        }
    }

    fun output(surface: Surface?) {
        if (released) return
        if (surface != null) flatView?.player = null
        player.setVideoSurface(surface)
        if (surface == null) flatView?.player = player
    }

    private fun position(): Long {
        val index = player.currentMediaItemIndex
        var pos = player.currentPosition.coerceAtLeast(0L)
        for (i in 0 until minOf(index, sources.size)) pos += sources[i].durationMilliseconds
        return pos
    }

    private fun duration(): Long = if (sources.size == 1 && player.duration > 0L) player.duration
        else sources.sumOf { it.durationMilliseconds }

    fun seek(fraction: Float) {
        val total = duration()
        if (total > 0 && fraction.isFinite()) seekTo((total * fraction.coerceIn(0f, 1f)).toLong())
    }

    fun skip(delta: Long) {
        if (sources.isEmpty()) return
        val target = (position() + delta).coerceAtLeast(0L)
        val total = duration()
        seekTo(if (total > 0L) target.coerceAtMost(total) else target)
    }

    private fun seekTo(time: Long) {
        var offset = time
        for ((i, item) in sources.withIndex()) {
            if (i == sources.lastIndex || offset < item.durationMilliseconds) {
                player.seekTo(i, offset)
                return
            }
            offset -= item.durationMilliseconds
        }
    }

    fun toggle() {
        if (released || !foreground || sources.isEmpty()) return
        if (player.playerError != null) {
            routes.fill(0)
            prepare(player.currentMediaItemIndex, player.currentPosition, true)
        } else if (player.playbackState == Player.STATE_ENDED) {
            player.seekTo(0, 0L)
            player.play()
        } else if (player.playWhenReady) player.pause() else player.play()
    }

    fun pause() {
        resumePlayback = resumePlayback || player.playWhenReady
        foreground = false
        player.pause()
    }

    fun release() {
        if (released) return
        released = true
        flatView?.player = null
        flatView = null
        player.release()
    }
}
