package dev.vrbili.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.composed
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.statusBarsPadding
import kotlinx.coroutines.launch
import coil3.compose.AsyncImage
import dev.vrbili.data.VideoCard
private val BiliPink = Color(0xFFFF6699)
private val VrNavy = Color(0xFF111522)
private val VrPanel = Color(0xFF1D2230)
private val VrTextMuted = Color(0xFFABB6CD)
private val Ice = Color(0xFF80DAFA)

/** Small self-drawn glyph set avoids packaging the entire extended Material icon font. */
internal enum class BiliGlyph { HOME, CATEGORY, DYNAMIC, PROFILE, SEARCH, VR, RECENTER, BACK, LIKE, FAVORITE, COMMENT, SHARE, PLAY, PAUSE, VOLUME, VOLUME_OFF, SPEED, MORE, HISTORY, WATCH_LATER, LIVE, RETRY }

@Composable
internal fun BiliIcon(glyph: BiliGlyph, modifier: Modifier = Modifier, tint: Color = Color.White, contentDescription: String? = null) {
    androidx.compose.foundation.Canvas(modifier.size(22.dp).semantics { this.contentDescription = contentDescription ?: glyph.name.lowercase() }) {
        val sx = size.width / 24f
        val sy = size.height / 24f
        fun p(vararg points: Float) = Path().apply {
            moveTo(points[0] * sx, points[1] * sy)
            var i = 2
            while (i + 1 < points.size) { lineTo(points[i] * sx, points[i + 1] * sy); i += 2 }
        }
        val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun line(vararg points: Float) = drawPath(p(*points), tint, style = stroke)
        when (glyph) {
            BiliGlyph.HOME -> { line(3f,11f,12f,3f,21f,11f); drawRoundRect(tint, Offset(5f*sx,10f*sy), Size(14f*sx,11f*sy), androidx.compose.ui.geometry.CornerRadius(2f*sx)); drawRect(VrPanel, Offset(10f*sx,15f*sy), Size(4f*sx,6f*sy)) }
            BiliGlyph.CATEGORY -> { drawRoundRect(tint,Offset(3f*sx,3f*sy),Size(8f*sx,8f*sy),androidx.compose.ui.geometry.CornerRadius(2f*sx)); drawRoundRect(tint,Offset(13f*sx,3f*sy),Size(8f*sx,8f*sy),androidx.compose.ui.geometry.CornerRadius(2f*sx)); drawRoundRect(tint,Offset(3f*sx,13f*sy),Size(8f*sx,8f*sy),androidx.compose.ui.geometry.CornerRadius(2f*sx)); drawRoundRect(tint,Offset(13f*sx,13f*sy),Size(8f*sx,8f*sy),androidx.compose.ui.geometry.CornerRadius(2f*sx)) }
            BiliGlyph.DYNAMIC -> { drawCircle(tint, 2f*sx, Offset(12f*sx,12f*sy)); drawCircle(tint, 1.1f*sx, Offset(12f*sx,4f*sy)); drawCircle(tint, 1.1f*sx, Offset(19f*sx,8f*sy)); drawCircle(tint, 1.1f*sx, Offset(18f*sx,17f*sy)); drawCircle(tint, 1.1f*sx, Offset(6f*sx,17f*sy)); drawCircle(tint, 1.1f*sx, Offset(5f*sx,8f*sy)); line(12f,6f,18f,9f,17f,16f,7f,16f,6f,9f,12f,6f) }
            BiliGlyph.PROFILE -> { drawCircle(tint, 4f*sx, Offset(12f*sx,8f*sy), style=stroke); drawArc(tint, 205f, 130f, false, Offset(4f*sx,12f*sy), Size(16f*sx,10f*sy), style=stroke) }
            BiliGlyph.SEARCH -> { drawCircle(tint, 7f*sx, Offset(10f*sx,10f*sy), style=stroke); line(15f,15f,21f,21f) }
            BiliGlyph.VR -> { drawRoundRect(tint,Offset(2f*sx,5f*sy),Size(20f*sx,14f*sy),androidx.compose.ui.geometry.CornerRadius(4f*sx),style=stroke); drawCircle(tint,2f*sx,Offset(8f*sx,12f*sy)); drawCircle(tint,2f*sx,Offset(16f*sx,12f*sy)); line(10f,4f,8f,1f); line(14f,4f,16f,1f) }
            BiliGlyph.RECENTER -> { drawArc(tint,45f,280f,false,Offset(3f*sx,3f*sy),Size(18f*sx,18f*sy),style=stroke); line(18f,4f,20f,8f,16f,8f) }
            BiliGlyph.BACK -> line(19f,12f,5f,12f,11f,6f,5f,12f,11f,18f)
            BiliGlyph.LIKE -> line(3f,11f,7f,11f,10f,5f,11f,3f,14f,4f,14f,9f,21f,9f,19f,20f,8f,20f,8f,11f,3f,11f)
            BiliGlyph.FAVORITE -> { val heart=p(12f,21f,4f,13f,3f,9f,4f,6f,7f,5f,12f,9f,17f,5f,20f,6f,21f,9f,20f,13f,12f,21f); drawPath(heart,tint,style=stroke) }
            BiliGlyph.COMMENT -> { drawRoundRect(tint,Offset(3f*sx,4f*sy),Size(18f*sx,13f*sy),androidx.compose.ui.geometry.CornerRadius(3f*sx),style=stroke); line(7f,17f,6f,21f,11f,17f) }
            BiliGlyph.SHARE -> line(14f,5f,21f,12f,14f,19f,14f,15f,7f,16f,4f,14f,5f,10f,14f,9f,14f,5f)
            BiliGlyph.PLAY -> drawPath(p(7f,4f,20f,12f,7f,20f,7f,4f),tint)
            BiliGlyph.PAUSE -> { drawRoundRect(tint,Offset(6f*sx,4f*sy),Size(4f*sx,16f*sy),androidx.compose.ui.geometry.CornerRadius(1f*sx)); drawRoundRect(tint,Offset(14f*sx,4f*sy),Size(4f*sx,16f*sy),androidx.compose.ui.geometry.CornerRadius(1f*sx)) }
            BiliGlyph.VOLUME -> { line(3f,10f,7f,10f,12f,6f,12f,18f,7f,14f,3f,14f,3f,10f); drawArc(tint,-50f,100f,false,Offset(7f*sx,4f*sy),Size(14f*sx,16f*sy),style=stroke) }
            BiliGlyph.VOLUME_OFF -> { line(3f,10f,7f,10f,12f,6f,12f,18f,7f,14f,3f,14f,3f,10f); line(16f,9f,21f,15f); line(21f,9f,16f,15f) }
            BiliGlyph.SPEED -> { drawCircle(tint,9f*sx,Offset(12f*sx,12f*sy),style=stroke); line(12f,12f,17f,8f) }
            BiliGlyph.MORE -> { listOf(6f,12f,18f).forEach { drawCircle(tint,1.5f*sx,Offset(it*sx,12f*sy)) } }
            BiliGlyph.HISTORY -> { drawArc(tint,35f,310f,false,Offset(3f*sx,3f*sy),Size(18f*sx,18f*sy),style=stroke); line(3f,5f,3f,10f,8f,10f); line(12f,7f,12f,12f,16f,14f) }
            BiliGlyph.WATCH_LATER -> { drawRoundRect(tint,Offset(3f*sx,4f*sy),Size(18f*sx,16f*sy),androidx.compose.ui.geometry.CornerRadius(3f*sx),style=stroke); line(12f,7f,12f,17f); line(7f,12f,17f,12f) }
            BiliGlyph.LIVE -> { drawRoundRect(tint,Offset(2f*sx,6f*sy),Size(20f*sx,14f*sy),androidx.compose.ui.geometry.CornerRadius(4f*sx),style=stroke); line(8f,4f,12f,8f,16f,4f); drawCircle(tint,1.3f*sx,Offset(9f*sx,13f*sy)); drawCircle(tint,1.3f*sx,Offset(15f*sx,13f*sy)) }
            BiliGlyph.RETRY -> { drawArc(tint,35f,290f,false,Offset(3f*sx,3f*sy),Size(18f*sx,18f*sy),style=stroke); line(17f,4f,21f,5f,20f,9f) }
        }
    }
}

private fun Modifier.vrClickTarget(
    id: String,
    callbacks: VrBiliCallbacks,
    action: () -> Unit,
): Modifier = composed {
    val latestReporter by rememberUpdatedState(callbacks.onTargetBoundsChanged)
    val latestAction by rememberUpdatedState(action)
    var focused by remember(id) { mutableStateOf(false) }
    DisposableEffect(id) { onDispose { latestReporter(id, null, null) } }
    this.onFocusChanged { focused = it.hasFocus }
        .then(if (focused) Modifier.border(2.dp, Ice, RoundedCornerShape(16.dp)) else Modifier)
        .onGloballyPositioned { coordinates ->
        val rect = coordinates.boundsInWindow()
        // Narrow clipped slivers at scrolling edges are not actionable gaze targets.
        if (rect.width >= 24f && rect.height >= 24f &&
            rect.width >= coordinates.size.width * .65f && rect.height >= coordinates.size.height * .50f
        ) latestReporter(id, rect) { latestAction() }
        else latestReporter(id, null, null)
    }
}

/** UI-only model. The data layer can map its API result into this stable presentation model. */
@Immutable
data class VrBiliVideo(
    val id: String,
    val title: String,
    val coverUrl: String? = null,
    val author: String = "",
    val duration: String = "",
    val views: String = "",
    val comments: String = "",
    val subtitle: String = "",
    val isLive: Boolean = false,
    val aid: Long = 0L,
    val cid: Long = 0L,
)

/** A comment rendered only when supplied by a real comments endpoint. */
@Immutable
data class VrBiliComment(
    val id: String,
    val author: String,
    val message: String,
    val publishedAt: String = "",
    val likes: String = "",
)

sealed class VrBiliLoadState<out T> {
    data object Loading : VrBiliLoadState<Nothing>()
    data class Ready<T>(val value: T) : VrBiliLoadState<T>()
    data class Failed(val message: String, val canRetry: Boolean = true) : VrBiliLoadState<Nothing>()
    data object Empty : VrBiliLoadState<Nothing>()
}

enum class VrBiliPage { HOME, CATEGORIES, DYNAMIC, PROFILE }
enum class VrBiliCategory(val label: String) { RECOMMEND("推荐"), ANIMATION("动画"), FILM("影视"), GAME("游戏"), TECH("科技"), LIFE("生活"), MUSIC("音乐") }

enum class VrBiliProfileSection { HISTORY, FAVORITES, WATCH_LATER }

/** Converts a real API result to the stable Compose presentation type. */
fun VideoCard.toVrBiliVideo(): VrBiliVideo = VrBiliVideo(
    id = bvid,
    title = title,
    aid = aid,
    cid = cid,
    coverUrl = coverUrl,
    author = author,
    duration = durationLabel,
    views = viewsLabel,
    comments = danmakuCount.toString(),
    subtitle = description,
)

@Immutable
data class VrBiliUiState(
    val page: VrBiliPage = VrBiliPage.HOME,
    val selectedCategory: VrBiliCategory = VrBiliCategory.RECOMMEND,
    val home: VrBiliLoadState<List<VrBiliVideo>> = VrBiliLoadState.Loading,
    val category: VrBiliLoadState<List<VrBiliVideo>> = VrBiliLoadState.Empty,
    val dynamic: VrBiliLoadState<List<VrBiliVideo>> = VrBiliLoadState.Empty,
    val history: VrBiliLoadState<List<VrBiliVideo>> = VrBiliLoadState.Empty,
    val favorites: VrBiliLoadState<List<VrBiliVideo>> = VrBiliLoadState.Empty,
    val watchLater: VrBiliLoadState<List<VrBiliVideo>> = VrBiliLoadState.Empty,
    val profileName: String? = null,
    val profileSection: VrBiliProfileSection = VrBiliProfileSection.HISTORY,
    val activeVideo: VrBiliVideo? = null,
    val searchQuery: String = "",
    val isVrMode: Boolean = false,
    val cinemaMode: Boolean = false,
    val isPlaying: Boolean = false,
    val progress: Float = 0f,
    val controlsVisible: Boolean = true,
    val feedMode: Boolean = false,
    val feedIndex: Int = 0,
    val commentsVisible: Boolean = true,
    val comments: VrBiliLoadState<List<VrBiliComment>> = VrBiliLoadState.Empty,
    val searchResults: VrBiliLoadState<List<VrBiliVideo>> = VrBiliLoadState.Empty,
    val playerSettingsVisible: Boolean = false,
    val panorama: Boolean = false,
    val projectionLabel: String = "平面",
    val stereoLabel: String = "单眼",
    val environmentLabel: String = "影院",
    val speedLabel: String = "1.0×",
    val muted: Boolean = false,
    val qualityLabel: String = "自动",
    val danmakuEnabled: Boolean = false,
    val partLabel: String = "",
    val hasMoreParts: Boolean = false,
)

@Immutable
class VrBiliCallbacks(
    val onNavigate: (VrBiliPage) -> Unit = {},
    val onCategorySelected: (VrBiliCategory) -> Unit = {},
    val onRetry: (VrBiliPage) -> Unit = {},
    val onSearch: (String) -> Unit = {},
    val onFeedModeChanged: (Boolean) -> Unit = {},
    val onFeedPageChanged: (Int) -> Unit = {},
    val onFeedPrevious: () -> Unit = {},
    val onFeedNext: () -> Unit = {},
    val onOpenVideo: (VrBiliVideo) -> Unit = {},
    val onBack: () -> Unit = {},
    val onPlayPause: () -> Unit = {},
    val onSeek: (Float) -> Unit = {},
    val onLike: (VrBiliVideo) -> Unit = {},
    val onFavorite: (VrBiliVideo) -> Unit = {},
    val onShare: (VrBiliVideo) -> Unit = {},
    val onComment: (VrBiliVideo) -> Unit = {},
    val onToggleComments: () -> Unit = {},
    val onRetryComments: (VrBiliVideo) -> Unit = {},
    val onChangeSpeed: () -> Unit = {},
    val onMorePlayerActions: () -> Unit = {},
    val onCycleProjection: () -> Unit = {},
    val onCycleStereo: () -> Unit = {},
    val onCycleEnvironment: () -> Unit = {},
    val onToggleMute: () -> Unit = {},
    val onOpenExternal: (VrBiliVideo) -> Unit = {},
    val onOpenProfileSection: (VrBiliProfileSection) -> Unit = {},
    val onToggleVr: () -> Unit = {},
    val onRecenter: () -> Unit = {},
    /** Screen-space coordinates in window pixels. The VR host can use these for dwell dispatch. */
    val onDwellClick: (Float, Float) -> Unit = { _, _ -> },
    /** Reports visible target bounds and its action in window pixels; null action removes a target. */
    val onTargetBoundsChanged: (String, Rect?, (() -> Unit)?) -> Unit = { _, _, _ -> },
    /** Reports the playback surface bounds in window pixels for mapping into the 1440x900 VR canvas. */
    val onVideoSurfaceBoundsChanged: (Rect?) -> Unit = {},
    val onLogin: () -> Unit = {},
    val onWatchLater: (VrBiliVideo) -> Unit = {},
    val onChangeQuality: () -> Unit = {},
    val onToggleDanmaku: () -> Unit = {},
    val onPickVideo: () -> Unit = {},
    val onNextPart: () -> Unit = {},
    val onLoadMore: () -> Unit = {},
    val onMoreComments: () -> Unit = {},
    val onToggleCinema: () -> Unit = {},
    val onSpatialPanelBoundsChanged: (String, Rect?) -> Unit = { _, _ -> },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VrBiliApp(
    state: VrBiliUiState,
    callbacks: VrBiliCallbacks = VrBiliCallbacks(),
    modifier: Modifier = Modifier,
    videoSurface: (@Composable (VrBiliVideo, Modifier) -> Unit)? = null,
) {
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(
            primary = BiliPink,
            secondary = Color(0xFF72D6FF),
            background = VrNavy,
            surface = VrPanel,
            onBackground = Color.White,
            onSurface = Color.White,
        ),
    ) {
        Surface(modifier = modifier.fillMaxSize(), color = VrNavy) {
            if (state.isVrMode) {
                SpatialWorkspace(state, callbacks, videoSurface)
            } else if (state.activeVideo != null) {
                VrBiliPlayerPage(state, callbacks, videoSurface)
            } else {
                Scaffold(
                    containerColor = VrNavy,
                    topBar = { VrBiliTopBar(state, callbacks) },
                    bottomBar = {
                        VrBiliBottomDock(
                            current = state.page,
                            isVr = state.isVrMode,
                            callbacks = callbacks,
                            modifier = Modifier.navigationBarsPadding(),
                        )
                    },
                ) { innerPadding ->
                    Box(Modifier.fillMaxSize().padding(innerPadding)) {
                        Surface(
                            modifier = Modifier.fillMaxSize()
                                .padding(horizontal = if (state.isVrMode) 28.dp else 0.dp, vertical = if (state.isVrMode) 12.dp else 0.dp)
                                .widthIn(max = if (state.isVrMode) 1360.dp else 10000.dp),
                            color = if (state.isVrMode) Color(0xFF171C29) else VrNavy,
                            shape = if (state.isVrMode) RoundedCornerShape(26.dp) else RoundedCornerShape(0.dp),
                            border = if (state.isVrMode) androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.1f)) else null,
                            shadowElevation = if (state.isVrMode) 14.dp else 0.dp,
                        ) {
                            when (state.page) {
                                VrBiliPage.HOME -> if (state.searchQuery.isNotBlank()) {
                                    VrBiliSearchPage(state.searchQuery, state.searchResults, callbacks)
                                } else VrBiliHomePage(state, callbacks, videoSurface)
                                VrBiliPage.CATEGORIES -> VrBiliCategoryPage(state.category, callbacks, state.selectedCategory)
                                VrBiliPage.DYNAMIC -> VrBiliDynamicPage(state.dynamic, callbacks)
                                VrBiliPage.PROFILE -> VrBiliProfilePage(state, callbacks)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Each surface is cropped out of this atlas and placed on its own plane by the VR renderer. */
@Composable
private fun SpatialWorkspace(
    state: VrBiliUiState,
    callbacks: VrBiliCallbacks,
    videoSurface: (@Composable (VrBiliVideo, Modifier) -> Unit)?,
) {
    // A constant logical atlas keeps button hitboxes and text sizes independent of the phone's pixels.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val atlasDensity = androidx.compose.ui.unit.Density((constraints.maxWidth / 1250f).coerceAtLeast(.4f))
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides atlasDensity) {
            androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.bodyLarge.copy(fontSize = 13.sp, lineHeight = 17.sp)) {
                SpatialAtlas(state, callbacks, videoSurface)
            }
        }
    }
}

@Composable
private fun SpatialAtlas(
    state: VrBiliUiState,
    callbacks: VrBiliCallbacks,
    videoSurface: (@Composable (VrBiliVideo, Modifier) -> Unit)?,
) {
    val feedVideos = (state.home as? VrBiliLoadState.Ready)?.value.orEmpty()
    val video = state.activeVideo ?: if (state.feedMode) feedVideos.getOrNull(state.feedIndex) else null
    val cinema = state.cinemaMode && video != null
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF080D17))) {
        val atlasWidth = maxWidth
        val atlasHeight = maxHeight
        @Composable
        fun window(id: String, x: Float, y: Float, w: Float, h: Float, content: @Composable () -> Unit) {
            SpatialWindow(id, callbacks,
                Modifier.offset(atlasWidth * (x / 1440f), atlasHeight * (y / 900f))
                    .width(atlasWidth * (w / 1440f)).height(atlasHeight * (h / 900f)), content)
        }
        if (cinema) {
            window("main", 155f, 10f, 1130f, 635f) {
                if (video != null) SpatialVideo(video, videoSurface)
            }
            window("controls", 155f, 675f, 1130f, 180f) {
                SpatialPlaybackControls(state, callbacks, video, cinema = true)
            }
        } else {
            window("main", 345f, 20f, 750f, 465f) {
                if (video != null) SpatialVideo(video, videoSurface)
                else SpatialBrowser(state, callbacks)
            }
            window("left", 5f, 20f, 320f, 625f) {
                SpatialLibrary(state, callbacks, video)
            }
            window("right", 1115f, 20f, 320f, 625f) {
                SpatialSideWindow(state, callbacks, video)
            }
            window("controls", 345f, 505f, 750f, 145f) {
                SpatialPlaybackControls(state, callbacks, video, cinema = false)
            }
            window("dock", 345f, 675f, 750f, 80f) {
                SpatialDock(state, callbacks)
            }
        }
    }
}

@Composable
private fun SpatialWindow(
    id: String,
    callbacks: VrBiliCallbacks,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val report by rememberUpdatedState(callbacks.onSpatialPanelBoundsChanged)
    DisposableEffect(id) { onDispose { report(id, null) } }
    Surface(
        modifier.onGloballyPositioned { report(id, it.boundsInWindow()) },
        color = Color(0xFF141D2C),
        shape = RoundedCornerShape(if (id == "main") 22.dp else 26.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF43516A).copy(alpha = .65f)),
    ) {
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(
            Color(0xFF202B40).copy(alpha = .54f), Color(0xFF0E1624).copy(alpha = .7f),
        )))) { content() }
    }
}

@Composable
private fun SpatialVideo(video: VrBiliVideo, videoSurface: (@Composable (VrBiliVideo, Modifier) -> Unit)?) {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        if (videoSurface != null) videoSurface(video, Modifier.fillMaxSize())
        else Text("播放器尚未连接", color = VrTextMuted)
    }
}

@Composable
private fun SpatialHeader(eyebrow: String, title: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(bottom = 12.dp)) {
        Text(eyebrow, color = Ice, fontSize = 10.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Medium)
        Text(title, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SpatialBrowser(state: VrBiliUiState, callbacks: VrBiliCallbacks) {
    val load = when {
        state.searchQuery.isNotBlank() -> state.searchResults
        state.page == VrBiliPage.CATEGORIES -> state.category
        state.page == VrBiliPage.PROFILE -> when (state.profileSection) {
            VrBiliProfileSection.HISTORY -> state.history
            VrBiliProfileSection.FAVORITES -> state.favorites
            VrBiliProfileSection.WATCH_LATER -> state.watchLater
        }
        state.page == VrBiliPage.DYNAMIC -> state.dynamic
        else -> state.home
    }
    val title = when {
        state.searchQuery.isNotBlank() -> "搜索结果"
        state.page == VrBiliPage.CATEGORIES -> state.selectedCategory.label
        state.page == VrBiliPage.PROFILE -> when (state.profileSection) {
            VrBiliProfileSection.HISTORY -> "观看历史"
            VrBiliProfileSection.FAVORITES -> "我的收藏"
            VrBiliProfileSection.WATCH_LATER -> "稍后再看"
        }
        state.page == VrBiliPage.DYNAMIC -> "关注动态"
        else -> "为你发现"
    }
    Column(Modifier.fillMaxSize().padding(17.dp, 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SpatialHeader("BILIBILI  /  DISCOVER", title, Modifier.weight(1f))
            Text(if (state.searchQuery.isNotBlank()) state.searchQuery else "在空间中，发现好内容",
                color = VrTextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 190.dp))
        }
        when (load) {
            is VrBiliLoadState.Ready -> {
                val videos = load.value
                var page by remember(state.page, state.profileSection, state.selectedCategory, state.searchQuery) { mutableStateOf(0) }
                val pages = ((videos.size + 5) / 6).coerceAtLeast(1)
                val safePage = page.coerceIn(0, pages - 1)
                if (videos.isEmpty()) SpatialMessage("这里暂时没有视频", "选择其他分类，或稍后刷新", Modifier.weight(1f))
                else Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(2) { row ->
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            repeat(3) { col ->
                                val video = videos.getOrNull(safePage * 6 + row * 3 + col)
                                Box(Modifier.weight(1f).fillMaxHeight()) {
                                    if (video != null) SpatialBrowseCard(video, callbacks)
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SpatialButton("上一页", "space-page-prev", callbacks, { page = (safePage - 1).coerceAtLeast(0) },
                        enabled = safePage > 0, modifier = Modifier.weight(1f))
                    Text("${safePage + 1} / $pages", color = VrTextMuted, fontSize = 11.sp)
                    SpatialButton(if (safePage < pages - 1) "下一页" else if (state.page == VrBiliPage.HOME) "加载更多" else "刷新内容", "space-page-next", callbacks,
                        { if (safePage < pages - 1) page = safePage + 1 else if (state.page == VrBiliPage.HOME) callbacks.onLoadMore() else callbacks.onRetry(state.page) },
                        modifier = Modifier.weight(1f))
                }
            }
            VrBiliLoadState.Loading -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = BiliPink, strokeWidth = 2.dp)
            }
            is VrBiliLoadState.Failed -> {
                SpatialMessage("暂时无法加载", load.message, Modifier.weight(1f))
                SpatialButton("重新加载", "space-browser-retry", callbacks, { callbacks.onRetry(state.page) }, Modifier.fillMaxWidth())
            }
            VrBiliLoadState.Empty -> SpatialMessage(if (state.page == VrBiliPage.DYNAMIC) "前往官方查看关注动态" else "这里暂时没有内容",
                if (state.page == VrBiliPage.DYNAMIC) "在左侧打开 B 站官网，查看你的账号内容" else "从底栏切换分类，或选择一个本地视频", Modifier.weight(1f))
        }
    }
}

@Composable
private fun SpatialBrowseCard(video: VrBiliVideo, callbacks: VrBiliCallbacks) {
    val action = { callbacks.onOpenVideo(video) }
    Column(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))
        .vrClickTarget("space-video-${video.id}", callbacks, action).clickable(onClick = action)) {
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF28364A))) {
            if (!video.coverUrl.isNullOrBlank()) AsyncImage(video.coverUrl, video.title,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .4f)))))
            Text(video.duration, color = Color.White, fontSize = 10.sp,
                modifier = Modifier.align(Alignment.BottomEnd).padding(7.dp, 4.dp))
        }
        Text(video.title, color = Color.White, fontSize = 12.sp, lineHeight = 17.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 5.dp))
        Text(video.author.ifBlank { "哔哩哔哩" }, color = VrTextMuted, fontSize = 10.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SpatialLibrary(state: VrBiliUiState, callbacks: VrBiliCallbacks, video: VrBiliVideo?) {
    Column(Modifier.fillMaxSize().padding(17.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(Modifier.size(35.dp), RoundedCornerShape(11.dp), color = BiliPink.copy(alpha = .15f)) {
                Box(contentAlignment = Alignment.Center) { BiliIcon(BiliGlyph.LIVE, tint = BiliPink) }
            }
            Column(Modifier.padding(start = 9.dp)) {
                Text("VR 哔哩", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("你的私人观影空间", color = VrTextMuted, fontSize = 10.sp)
            }
        }
        Box(Modifier.padding(vertical = 5.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = .08f)))
        if (video != null) {
            Text(if (state.feedMode && state.activeVideo == null) "正在刷视频" else "正在观看", color = Ice, fontSize = 10.sp, letterSpacing = 2.sp)
            Text(video.title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 17.sp,
                lineHeight = 25.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
            Text(video.author.ifBlank { if (video.id.startsWith("content://")) "本地媒体" else "哔哩哔哩" },
                color = VrTextMuted, fontSize = 12.sp)
            if (video.views.isNotBlank()) Text("${video.views} 次播放", color = VrTextMuted, fontSize = 11.sp)
            Text(video.subtitle, color = VrTextMuted, fontSize = 11.sp, lineHeight = 18.sp,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (!video.id.startsWith("content://")) {
                SpatialButton("收藏到本机", "space-favorite", callbacks, { callbacks.onFavorite(video) }, Modifier.fillMaxWidth(), glyph = BiliGlyph.FAVORITE)
                SpatialButton("稍后再看", "space-watch-later", callbacks, { callbacks.onWatchLater(video) }, Modifier.fillMaxWidth(), glyph = BiliGlyph.WATCH_LATER)
            }
            if (state.hasMoreParts) SpatialButton("下一分 P  ${state.partLabel}", "space-next-part", callbacks, callbacks.onNextPart, Modifier.fillMaxWidth())
            if (state.activeVideo != null) SpatialButton("返回浏览", "space-close-video", callbacks, callbacks.onBack, Modifier.fillMaxWidth(), glyph = BiliGlyph.BACK)
            else SpatialButton("退出刷视频", "space-close-feed", callbacks, { callbacks.onFeedModeChanged(false) }, Modifier.fillMaxWidth(), glyph = BiliGlyph.BACK)
        } else {
            var query by remember(state.searchQuery) { mutableStateOf(state.searchQuery) }
            val keyboard = LocalSoftwareKeyboardController.current
            OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("搜索视频 / BV 号", fontSize = 12.sp) }, shape = RoundedCornerShape(15.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); callbacks.onSearch(query.trim()) }))
            SpatialButton("搜索", "space-search", callbacks, { keyboard?.hide(); callbacks.onSearch(query.trim()) }, Modifier.fillMaxWidth(), glyph = BiliGlyph.SEARCH)
            if (state.page == VrBiliPage.CATEGORIES) {
                Text("全部分区", color = Ice, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                VrBiliCategory.entries.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        pair.forEach { category ->
                            SpatialButton(category.label, "space-category-${category.name}", callbacks,
                                { callbacks.onCategorySelected(category) }, Modifier.weight(1f), active = state.selectedCategory == category)
                        }
                    }
                }
            } else {
                SpatialButton("观看历史", "space-history", callbacks, { callbacks.onOpenProfileSection(VrBiliProfileSection.HISTORY) }, Modifier.fillMaxWidth(), glyph = BiliGlyph.HISTORY)
                SpatialButton("我的收藏", "space-collections", callbacks, { callbacks.onOpenProfileSection(VrBiliProfileSection.FAVORITES) }, Modifier.fillMaxWidth(), glyph = BiliGlyph.FAVORITE)
                SpatialButton("稍后再看", "space-later", callbacks, { callbacks.onOpenProfileSection(VrBiliProfileSection.WATCH_LATER) }, Modifier.fillMaxWidth(), glyph = BiliGlyph.WATCH_LATER)
                SpatialButton("本地视频", "space-local", callbacks, callbacks.onPickVideo, Modifier.fillMaxWidth(), glyph = BiliGlyph.PLAY)
                SpatialButton("B 站账号 ↗", "space-login", callbacks, callbacks.onLogin, Modifier.fillMaxWidth(), glyph = BiliGlyph.PROFILE)
            }
            Spacer(Modifier.weight(1f))
            Text("将视线停在按钮上，等进度圈完成即可点击。\n手柄 A 确认  ·  B 返回", color = VrTextMuted,
                fontSize = 10.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun SpatialSideWindow(state: VrBiliUiState, callbacks: VrBiliCallbacks, video: VrBiliVideo?) {
    var showRecommendations by remember(video?.id) { mutableStateOf(video == null || video.id.startsWith("content://")) }
    androidx.compose.runtime.LaunchedEffect(video?.id) {
        if (video != null && state.feedMode && state.activeVideo == null && !video.id.startsWith("content://")) {
            callbacks.onRetryComments(video)
        }
    }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (video != null && !video.id.startsWith("content://")) SpatialButton("评论", "space-tab-comments", callbacks,
                { showRecommendations = false; if (!state.commentsVisible) callbacks.onToggleComments() },
                Modifier.weight(1f), active = !showRecommendations)
            SpatialButton("接着看", "space-tab-recommend", callbacks, { showRecommendations = true }, Modifier.weight(1f), active = showRecommendations)
        }
        if (!showRecommendations && video != null) {
            VrBiliCommentsPanel(video, state.comments, callbacks, Modifier.weight(1f).fillMaxWidth())
        } else {
            SpatialHeader("UP NEXT", "接着发现", Modifier.padding(horizontal = 4.dp))
            val recommendations = (state.home as? VrBiliLoadState.Ready)?.value.orEmpty().filter { it.id != video?.id }
            val list = if (video == null && state.page == VrBiliPage.HOME && state.searchQuery.isBlank() && recommendations.size > 6) recommendations.drop(6) else recommendations
            var page by remember { mutableStateOf(0) }
            val pages = ((list.size + 1) / 2).coerceAtLeast(1)
            val current = page.coerceIn(0, pages - 1)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                list.drop(current * 2).take(2).forEach { item ->
                    val open = { callbacks.onOpenVideo(item) }
                    Column(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .vrClickTarget("space-upnext-${item.id}", callbacks, open).clickable(onClick = open)) {
                        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF28364A))) {
                            if (!item.coverUrl.isNullOrBlank()) AsyncImage(item.coverUrl, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                        Text(item.title, fontSize = 12.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = Color.White, modifier = Modifier.padding(top = 5.dp))
                        Text(item.author, color = VrTextMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (list.isEmpty()) SpatialMessage("推荐尚未加载", "加载热门内容后显示", Modifier.fillMaxSize())
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpatialButton("上一组", "space-next-prev", callbacks, { page = (current - 1).coerceAtLeast(0) }, Modifier.weight(1f), enabled = current > 0)
                SpatialButton("下一组", "space-next-next", callbacks, { page = (current + 1).coerceAtMost(pages - 1) }, Modifier.weight(1f), enabled = current < pages - 1)
            }
        }
    }
}

@Composable
private fun SpatialPlaybackControls(state: VrBiliUiState, callbacks: VrBiliCallbacks, video: VrBiliVideo?, cinema: Boolean) {
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.Center) {
        if (video == null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("选择视频，开启私人影院", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text("视频居中  ·  详情在左  ·  评论在右", color = VrTextMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp))
                }
                SpatialButton("本地选片", "space-pick-control", callbacks, callbacks.onPickVideo, glyph = BiliGlyph.PLAY, active = true)
            }
            return@Column
        }
        Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = .12f))) {
            Box(Modifier.fillMaxWidth(state.progress.coerceIn(0f, 1f)).height(3.dp).background(BiliPink))
        }
        Spacer(Modifier.height(8.dp))
        if (state.playerSettingsVisible) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                SpatialButton("返回", "space-settings-back", callbacks, callbacks.onMorePlayerActions, Modifier.weight(1f), glyph = BiliGlyph.BACK)
                SpatialButton(state.projectionLabel, "space-projection", callbacks, callbacks.onCycleProjection, Modifier.weight(1f))
                SpatialButton(state.stereoLabel, "space-stereo", callbacks, callbacks.onCycleStereo, Modifier.weight(1f))
                SpatialButton(state.speedLabel, "space-speed", callbacks, callbacks.onChangeSpeed, Modifier.weight(1f))
                SpatialButton(if (state.muted) "开声音" else "静音", "space-muted", callbacks, callbacks.onToggleMute, Modifier.weight(1f), active = state.muted)
                if (!video.id.startsWith("content://")) SpatialButton(state.qualityLabel, "space-quality", callbacks, callbacks.onChangeQuality, Modifier.weight(1f))
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                val feed = state.feedMode && state.activeVideo == null
                SpatialButton(if (feed) "上一条" else "后退 5%", "space-seek-back", callbacks,
                    { if (feed) callbacks.onFeedPrevious() else callbacks.onSeek((state.progress - .05f).coerceAtLeast(0f)) },
                    Modifier.weight(1f), enabled = !feed || state.feedIndex > 0)
                SpatialButton(if (state.isPlaying) "暂停" else "播放", "space-play", callbacks, callbacks.onPlayPause,
                    Modifier.weight(1f), glyph = if (state.isPlaying) BiliGlyph.PAUSE else BiliGlyph.PLAY, active = true)
                SpatialButton(if (feed) "下一条" else "快进 5%", "space-seek-forward", callbacks,
                    { if (feed) callbacks.onFeedNext() else callbacks.onSeek((state.progress + .05f).coerceAtMost(1f)) }, Modifier.weight(1f))
                SpatialButton(if (cinema) "退出影院" else "全屏影院", "space-cinema", callbacks, callbacks.onToggleCinema,
                    Modifier.weight(1.2f), glyph = BiliGlyph.VR)
                SpatialButton("设置", "space-settings", callbacks, callbacks.onMorePlayerActions, Modifier.weight(.8f), glyph = BiliGlyph.MORE)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(if (state.playerSettingsVisible) "投影  /  立体  /  倍速  /  声音  /  清晰度" else video.title,
                color = VrTextMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (cinema) {
                TextButton(onClick = callbacks.onRecenter, modifier = Modifier.height(30.dp).vrClickTarget("space-cinema-recenter", callbacks, callbacks.onRecenter),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) { Text("回正", fontSize = 10.sp, color = Ice) }
                TextButton(onClick = callbacks.onToggleVr, modifier = Modifier.height(30.dp).vrClickTarget("space-cinema-vr-exit", callbacks, callbacks.onToggleVr),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) { Text("退出 VR", fontSize = 10.sp, color = VrTextMuted) }
            } else Text("${(state.progress.coerceIn(0f, 1f) * 100).toInt()}%", color = VrTextMuted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun SpatialDock(state: VrBiliUiState, callbacks: VrBiliCallbacks) {
    Row(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        SpatialButton("推荐", "space-nav-home", callbacks, { callbacks.onNavigate(VrBiliPage.HOME) }, Modifier.weight(1f), glyph = BiliGlyph.HOME, active = state.page == VrBiliPage.HOME && !state.feedMode)
        SpatialButton("分类", "space-nav-category", callbacks, { callbacks.onNavigate(VrBiliPage.CATEGORIES) }, Modifier.weight(1f), glyph = BiliGlyph.CATEGORY, active = state.page == VrBiliPage.CATEGORIES)
        SpatialButton("刷视频", "space-nav-feed", callbacks, {
            if (state.activeVideo != null) callbacks.onBack()
            callbacks.onFeedModeChanged(!state.feedMode || state.activeVideo != null)
        }, Modifier.weight(1.1f), glyph = BiliGlyph.PLAY, active = state.feedMode)
        SpatialButton("我的", "space-nav-profile", callbacks, { callbacks.onNavigate(VrBiliPage.PROFILE) }, Modifier.weight(1f), glyph = BiliGlyph.PROFILE, active = state.page == VrBiliPage.PROFILE)
        Box(Modifier.height(24.dp).width(1.dp).background(Color.White.copy(alpha = .12f)))
        SpatialButton("本地", "space-nav-local", callbacks, callbacks.onPickVideo, Modifier.weight(.9f))
        SpatialButton("回正", "space-nav-recenter", callbacks, callbacks.onRecenter, Modifier.weight(.9f), glyph = BiliGlyph.RECENTER)
        SpatialButton("退出 VR", "space-nav-vr-exit", callbacks, callbacks.onToggleVr, Modifier.weight(.9f))
    }
}

@Composable
private fun SpatialButton(
    label: String,
    id: String,
    callbacks: VrBiliCallbacks,
    action: () -> Unit,
    modifier: Modifier = Modifier,
    glyph: BiliGlyph? = null,
    active: Boolean = false,
    enabled: Boolean = true,
) {
    var focused by remember(id) { mutableStateOf(false) }
    val shape = RoundedCornerShape(13.dp)
    val tint = if (!enabled) Color(0xFF5D6980) else if (active) BiliPink else Color(0xFFDDE5F2)
    Row(modifier.height(43.dp).clip(shape)
        .background(if (focused) Ice.copy(alpha = .15f) else if (active) BiliPink.copy(alpha = .14f) else Color.White.copy(alpha = .035f))
        .border(1.dp, if (focused) Ice else if (active) BiliPink.copy(alpha = .4f) else Color.White.copy(alpha = .06f), shape)
        .onFocusChanged { focused = it.isFocused }
        .then(if (enabled) Modifier.vrClickTarget(id, callbacks, action) else Modifier)
        .clickable(enabled = enabled, onClick = action).padding(horizontal = 9.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (glyph != null) {
            BiliIcon(glyph, Modifier.size(17.dp), tint = tint, contentDescription = label)
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = tint, fontSize = 11.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SpatialMessage(title: String, message: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(14.dp)) {
            Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text(message, color = VrTextMuted, fontSize = 11.sp, lineHeight = 18.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VrBiliTopBar(state: VrBiliUiState, callbacks: VrBiliCallbacks) {
    var query by remember(state.searchQuery) { mutableStateOf(state.searchQuery) }
    val compact = LocalConfiguration.current.screenWidthDp < 390
    val keyboard = LocalSoftwareKeyboardController.current
    TopAppBar(
        modifier = Modifier.padding(horizontal = if (state.isVrMode) 28.dp else 0.dp),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = VrNavy,
            titleContentColor = Color.White,
        ),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!compact) {
                    BiliIcon(BiliGlyph.LIVE, Modifier.size(32.dp), BiliPink, "VR 哔哩")
                    Spacer(Modifier.width(6.dp))
                    Text("VR 哔哩", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Spacer(Modifier.width(12.dp))
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f).height(54.dp).widthIn(min = 80.dp),
                    shape = RoundedCornerShape(24.dp),
                    singleLine = true,
                    placeholder = { Text(if (state.isVrMode) "搜索整个空间" else "搜索视频", color = VrTextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        keyboard?.hide()
                        callbacks.onSearch(query.trim())
                    }),
                    trailingIcon = {
                        IconButton(onClick = { keyboard?.hide(); callbacks.onSearch(query.trim()) }, modifier = Modifier.vrClickTarget("submit-search", callbacks) { keyboard?.hide(); callbacks.onSearch(query.trim()) }) {
                            BiliIcon(BiliGlyph.SEARCH, tint = BiliPink, contentDescription = "提交搜索")
                        }
                    },
                )
            }
        },
        actions = {
            if (state.isVrMode) IconButton(onClick = callbacks.onRecenter, modifier = Modifier.vrClickTarget("recenter", callbacks, callbacks.onRecenter)) { BiliIcon(BiliGlyph.RECENTER, contentDescription = "重新校准视线") }
            if (compact) IconButton(onClick = callbacks.onToggleVr, modifier = Modifier.vrClickTarget("toggle-vr", callbacks, callbacks.onToggleVr)) { BiliIcon(BiliGlyph.VR, contentDescription = "切换VR") }
        },
    )
}

@Composable
private fun VrBiliBottomDock(
    current: VrBiliPage,
    isVr: Boolean,
    callbacks: VrBiliCallbacks,
    modifier: Modifier = Modifier,
) {
    // In VR this is projected as a separate lower panel. It never overlaps the video rectangle.
    Box(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier.shadow(10.dp, RoundedCornerShape(28.dp)),
            color = VrPanel,
            tonalElevation = 6.dp,
            shape = RoundedCornerShape(28.dp),
        ) {
            Row(
                Modifier.horizontalScroll(rememberScrollState())
                    .padding(horizontal = if (isVr) 10.dp else 5.dp, vertical = if (isVr) 7.dp else 3.dp),
                horizontalArrangement = Arrangement.spacedBy(if (isVr) 8.dp else 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                VrNavItem(current == VrBiliPage.HOME, "首页", BiliGlyph.HOME, "nav-home", callbacks, isVr) { callbacks.onNavigate(VrBiliPage.HOME) }
                VrNavItem(current == VrBiliPage.CATEGORIES, "分类", BiliGlyph.CATEGORY, "nav-categories", callbacks, isVr) { callbacks.onNavigate(VrBiliPage.CATEGORIES) }
                VrNavItem(current == VrBiliPage.DYNAMIC, "动态", BiliGlyph.DYNAMIC, "nav-dynamic", callbacks, isVr) { callbacks.onNavigate(VrBiliPage.DYNAMIC) }
                VrNavItem(current == VrBiliPage.PROFILE, "我的", BiliGlyph.PROFILE, "nav-profile", callbacks, isVr) { callbacks.onNavigate(VrBiliPage.PROFILE) }
                if (isVr) {
                    VrNavItem(false, "回正", BiliGlyph.RECENTER, "nav-recenter", callbacks, isVr, callbacks.onRecenter)
                    VrNavItem(false, "退出 VR", BiliGlyph.VR, "nav-vr", callbacks, isVr, callbacks.onToggleVr)
                } else {
                    VrNavItem(false, "VR", BiliGlyph.VR, "nav-vr", callbacks, isVr, callbacks.onToggleVr)
                }
            }
        }
    }
}

@Composable
private fun VrNavItem(selected: Boolean, label: String, glyph: BiliGlyph, targetId: String, callbacks: VrBiliCallbacks, isVr: Boolean, onClick: () -> Unit) {
    val tint = if (selected) BiliPink else VrTextMuted
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier.widthIn(min = if (isVr) 76.dp else 56.dp).clip(RoundedCornerShape(22.dp))
            .background(if (focused) Color.White.copy(alpha = .12f) else Color.Transparent)
            .then(if (focused || selected) Modifier.border(1.dp, if (focused) BiliPink else BiliPink.copy(alpha = .45f), RoundedCornerShape(22.dp)) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .vrClickTarget(targetId, callbacks, onClick)
            .clickable(onClick = onClick)
            .padding(horizontal = if (isVr) 12.dp else 9.dp, vertical = if (isVr) 10.dp else 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BiliIcon(glyph, tint = tint, contentDescription = label)
        Text(label, color = tint, fontSize = 10.sp, fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Normal)
        if (selected) Box(Modifier.padding(top = 3.dp).width(15.dp).height(2.dp).clip(CircleShape).background(BiliPink))
    }
}

@Composable
private fun VrBiliHomePage(state: VrBiliUiState, callbacks: VrBiliCallbacks, videoSurface: (@Composable (VrBiliVideo, Modifier) -> Unit)?) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("推荐", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("热门视频", color = VrTextMuted, fontSize = 12.sp)
            }
            TextButton(onClick = callbacks.onPickVideo, modifier = Modifier.vrClickTarget("home-local", callbacks, callbacks.onPickVideo)) {
                Text("本地视频", color = Ice, fontSize = 13.sp)
            }
            androidx.compose.material3.OutlinedButton(
                onClick = { callbacks.onFeedModeChanged(!state.feedMode) },
                modifier = Modifier.vrClickTarget("feed-toggle", callbacks) { callbacks.onFeedModeChanged(!state.feedMode) },
                shape = RoundedCornerShape(20.dp),
            ) {
                BiliIcon(BiliGlyph.PLAY, modifier = Modifier.size(16.dp), tint = BiliPink)
                Spacer(Modifier.width(5.dp))
                Text(if (state.feedMode) "退出刷视频" else "沉浸刷视频", fontSize = 12.sp)
            }
        }
        if (state.feedMode) {
            VrFeedPager(state.home, state, callbacks, videoSurface, Modifier.weight(1f))
            FeedPageButtons(
                currentIndex = state.feedIndex,
                itemCount = (state.home as? VrBiliLoadState.Ready)?.value.orEmpty().size,
                callbacks = callbacks,
                modifier = Modifier.fillMaxWidth().padding(top = 7.dp, bottom = 4.dp),
            )
        }
        else VrVideoContent(state.home, callbacks, VrBiliPage.HOME, Modifier.weight(1f))
    }
}

@Composable
private fun FeedPageButtons(currentIndex: Int, itemCount: Int, callbacks: VrBiliCallbacks, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(
            onClick = callbacks.onFeedPrevious,
            enabled = currentIndex > 0,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp),
            modifier = Modifier.weight(1f).height(52.dp)
                .then(if (currentIndex > 0) Modifier.vrClickTarget("feed-previous", callbacks, callbacks.onFeedPrevious) else Modifier),
            shape = RoundedCornerShape(18.dp),
        ) {
            BiliIcon(BiliGlyph.BACK, tint = if (currentIndex > 0) BiliPink else VrTextMuted, contentDescription = "上一条")
            Spacer(Modifier.width(9.dp))
            Text("上一条", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Text("${(currentIndex + 1).coerceIn(0, itemCount)} / $itemCount", color = VrTextMuted, fontSize = 13.sp)
        OutlinedButton(
            onClick = callbacks.onFeedNext,
            enabled = itemCount > 0 && currentIndex < itemCount - 1,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp),
            modifier = Modifier.weight(1f).height(52.dp)
                .then(if (itemCount > 0 && currentIndex < itemCount - 1) Modifier.vrClickTarget("feed-next", callbacks, callbacks.onFeedNext) else Modifier),
            shape = RoundedCornerShape(18.dp),
        ) {
            Text("下一条", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(9.dp))
            BiliIcon(BiliGlyph.BACK, Modifier.graphicsLayer { rotationZ = 180f }, tint = if (itemCount > 0 && currentIndex < itemCount - 1) BiliPink else VrTextMuted, contentDescription = "下一条")
        }
    }
}

@Composable
private fun VrBiliSearchPage(query: String, load: VrBiliLoadState<List<VrBiliVideo>>, callbacks: VrBiliCallbacks) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BiliIcon(BiliGlyph.SEARCH, tint = BiliPink, contentDescription = "搜索")
            Column(Modifier.weight(1f)) {
                Text("搜索结果", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(query, color = VrTextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = { callbacks.onSearch("") },
                modifier = Modifier.height(52.dp).vrClickTarget("search-back-home", callbacks) { callbacks.onSearch("") },
                shape = RoundedCornerShape(16.dp),
            ) {
                Text("返回推荐")
            }
        }
        VrVideoContent(load, callbacks, VrBiliPage.HOME, Modifier.weight(1f), onRetry = { callbacks.onSearch(query) }, emptyTitle = "没有找到视频", emptyMessage = "试试其他关键词。")
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun VrFeedPager(
    load: VrBiliLoadState<List<VrBiliVideo>>,
    state: VrBiliUiState,
    callbacks: VrBiliCallbacks,
    videoSurface: (@Composable (VrBiliVideo, Modifier) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    when (load) {
        VrBiliLoadState.Loading -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = BiliPink) }
        VrBiliLoadState.Empty -> VrEmptyState("推荐尚未加载", "加载真实热门内容后即可上下滑动浏览", onRetry = { callbacks.onRetry(VrBiliPage.HOME) }, modifier = modifier)
        is VrBiliLoadState.Failed -> VrEmptyState(load.message, "请检查网络后重试", onRetry = { callbacks.onRetry(VrBiliPage.HOME) }, showRetry = load.canRetry, modifier = modifier)
        is VrBiliLoadState.Ready -> {
            val videos = load.value
            if (videos.isEmpty()) VrEmptyState("没有可刷的视频", "刷新推荐后再试", onRetry = { callbacks.onRetry(VrBiliPage.HOME) }, modifier = modifier)
            else {
                val pagerState = rememberPagerState(initialPage = state.feedIndex.coerceIn(0, videos.lastIndex)) { videos.size }
                androidx.compose.runtime.LaunchedEffect(pagerState.settledPage) {
                    if (state.feedIndex != pagerState.settledPage) callbacks.onFeedPageChanged(pagerState.settledPage)
                }
                androidx.compose.runtime.LaunchedEffect(state.feedIndex, videos.size) {
                    val requestedPage = state.feedIndex.coerceIn(0, videos.lastIndex)
                    if (pagerState.currentPage != requestedPage) pagerState.scrollToPage(requestedPage)
                }
                VerticalPager(state = pagerState, modifier = modifier.fillMaxSize(), key = { index -> videos[index].id }) { page ->
                    val video = videos[page]
                    Column(Modifier.fillMaxSize().padding(bottom = 5.dp)) {
                        Box(
                            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(14.dp)).background(Color.Black)
                                .then(if (page == pagerState.settledPage) Modifier.border(1.dp, Color.White.copy(alpha = .08f), RoundedCornerShape(14.dp)) else Modifier),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (videoSurface != null && page == state.feedIndex) videoSurface(video, Modifier.fillMaxSize())
                            else if (!video.coverUrl.isNullOrBlank()) AsyncImage(video.coverUrl, video.title, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(video.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        Text("${video.author}  ·  ${video.views}播放", color = VrTextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            FeedAction(if (state.isPlaying) "暂停" else "播放", if (state.isPlaying) BiliGlyph.PAUSE else BiliGlyph.PLAY, "feed-play-${video.id}", callbacks, callbacks.onPlayPause)
                            FeedAction("官网点赞 ↗", BiliGlyph.LIKE, "feed-like-${video.id}", callbacks) { callbacks.onLike(video) }
                            FeedAction("收藏", BiliGlyph.FAVORITE, "feed-favorite-${video.id}", callbacks) { callbacks.onFavorite(video) }
                            FeedAction("评论", BiliGlyph.COMMENT, "feed-comment-${video.id}", callbacks) {
                                callbacks.onOpenVideo(video)
                            }
                            FeedAction("详情", BiliGlyph.MORE, "feed-detail-${video.id}", callbacks) { callbacks.onOpenVideo(video) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedAction(label: String, glyph: BiliGlyph, id: String, callbacks: VrBiliCallbacks, onClick: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(14.dp)).vrClickTarget(id, callbacks, onClick).clickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        BiliIcon(glyph, Modifier.size(17.dp), tint = VrTextMuted, contentDescription = label)
        Spacer(Modifier.width(5.dp))
        Text(label, fontSize = 12.sp, color = VrTextMuted)
    }
}

@Composable
private fun VrBiliCategoryPage(load: VrBiliLoadState<List<VrBiliVideo>>, callbacks: VrBiliCallbacks, selected: VrBiliCategory) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("频道分类", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            VrBiliCategory.entries.forEach { category ->
                FilterChip(
                    selected = selected == category,
                    onClick = { callbacks.onCategorySelected(category) },
                    label = { Text(category.label) },
                    modifier = Modifier.vrClickTarget("category-${category.name.lowercase()}", callbacks) { callbacks.onCategorySelected(category) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        VrVideoContent(load, callbacks, VrBiliPage.CATEGORIES, Modifier.weight(1f))
    }
}

@Composable
private fun VrBiliDynamicPage(load: VrBiliLoadState<List<VrBiliVideo>>, callbacks: VrBiliCallbacks) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("动态", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("关注的 UP 主和频道更新", color = VrTextMuted, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
        if (load is VrBiliLoadState.Failed) {
            val open = { callbacks.onRetry(VrBiliPage.DYNAMIC) }
            Surface(shape = RoundedCornerShape(20.dp), color = VrPanel) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("关注动态由哔哩哔哩官网提供。请在官网登录，账号信息由官网管理。")
                    OutlinedButton(onClick = open, modifier = Modifier.vrClickTarget("web-dynamic", callbacks, open)) {
                        Text("打开 B 站动态")
                    }
                }
            }
        } else VrVideoContent(load, callbacks, VrBiliPage.DYNAMIC, Modifier.weight(1f))
    }
}

@Composable
private fun VrBiliProfilePage(state: VrBiliUiState, callbacks: VrBiliCallbacks) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = VrPanel), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(Modifier.size(58.dp), CircleShape, color = Color(0xFF394359)) { BiliIcon(BiliGlyph.PROFILE, Modifier.padding(17.dp), contentDescription = "账户头像") }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(state.profileName ?: "未登录", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text(if (state.profileName == null) "历史、收藏与稍后再看保存在本机" else "VR 观看记录与账户中心", color = VrTextMuted)
                }
                androidx.compose.material3.Button(onClick = callbacks.onLogin, modifier = Modifier.vrClickTarget("profile-login", callbacks, callbacks.onLogin)) {
                    Text(if (state.profileName == null) "去官网登录 ↗" else "空间 ↗")
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            ProfileAction("历史", BiliGlyph.HISTORY, "profile-history", callbacks) { callbacks.onOpenProfileSection(VrBiliProfileSection.HISTORY) }
            ProfileAction("收藏", BiliGlyph.FAVORITE, "profile-favorites", callbacks) { callbacks.onOpenProfileSection(VrBiliProfileSection.FAVORITES) }
            ProfileAction("稍后再看", BiliGlyph.WATCH_LATER, "profile-watch-later", callbacks) { callbacks.onOpenProfileSection(VrBiliProfileSection.WATCH_LATER) }
        }
        val (title, load) = when (state.profileSection) {
            VrBiliProfileSection.HISTORY -> "观看历史" to state.history
            VrBiliProfileSection.FAVORITES -> "我的收藏" to state.favorites
            VrBiliProfileSection.WATCH_LATER -> "稍后再看" to state.watchLater
        }
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        VrVideoContent(load, callbacks, VrBiliPage.PROFILE, Modifier.weight(1f))
    }
}

@Composable
private fun RowScope.ProfileAction(label: String, icon: BiliGlyph, targetId: String, callbacks: VrBiliCallbacks, onClick: () -> Unit) {
    Card(Modifier.weight(1f).vrClickTarget(targetId, callbacks, onClick).clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = VrPanel)) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            BiliIcon(icon, tint = BiliPink, contentDescription = label)
            Text(label, fontSize = 12.sp, color = VrTextMuted)
        }
    }
}

@Composable
private fun VrPageWithHeader(title: String, subtitle: String, load: VrBiliLoadState<List<VrBiliVideo>>, callbacks: VrBiliCallbacks, page: VrBiliPage) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(10.dp))
            Text(subtitle, color = VrTextMuted)
        }
        VrVideoContent(load, callbacks, page, Modifier.weight(1f))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VrVideoContent(
    load: VrBiliLoadState<List<VrBiliVideo>>,
    callbacks: VrBiliCallbacks,
    page: VrBiliPage,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit = { callbacks.onRetry(page) },
    emptyTitle: String = "这里暂时没有内容",
    emptyMessage: String = "接口尚未加载或你还没有登录",
) {
    when (load) {
        VrBiliLoadState.Loading -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = BiliPink) }
        VrBiliLoadState.Empty -> VrEmptyState(emptyTitle, emptyMessage, onRetry = onRetry, modifier = modifier)
        is VrBiliLoadState.Failed -> VrEmptyState(load.message, "请检查网络或稍后重试", onRetry = onRetry, showRetry = load.canRetry, modifier = modifier)
        is VrBiliLoadState.Ready -> {
            if (load.value.isEmpty()) VrEmptyState(emptyTitle, emptyMessage, onRetry = onRetry, modifier = modifier)
            else {
                val gridState = rememberLazyGridState()
                val scope = rememberCoroutineScope()
                BoxWithConstraints(modifier.fillMaxSize()) {
                    val columns = when {
                        maxWidth >= 1120.dp -> 5
                        maxWidth >= 800.dp -> 4
                        maxWidth >= 520.dp -> 3
                        maxWidth >= 268.dp -> 2
                        else -> 1
                    }
                    Column(Modifier.fillMaxSize()) {
                        LazyVerticalGrid(
                            state = gridState,
                            modifier = Modifier.weight(1f),
                            columns = GridCells.Fixed(columns),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 2.dp, end = 2.dp, top = 6.dp, bottom = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(11.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            items(load.value, key = { it.id }) { video -> VrVideoCard(video, callbacks, compactMetadata = columns >= 4) { callbacks.onOpenVideo(video) } }
                        }
                        val mayFetch = page == VrBiliPage.HOME
                        if (gridState.canScrollBackward || gridState.canScrollForward || mayFetch) {
                            PageStepper(
                                callbacks, "list", gridState.canScrollBackward, gridState.canScrollForward,
                                if (mayFetch) callbacks.onLoadMore else null,
                            ) { direction ->
                                scope.launch { gridState.animateScrollBy(gridState.layoutInfo.viewportSize.height * .84f * direction) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageStepper(
    callbacks: VrBiliCallbacks,
    id: String,
    canBack: Boolean,
    canForward: Boolean,
    fetch: (() -> Unit)?,
    scroll: (Int) -> Unit,
) {
    val back: () -> Unit = { scroll(-1) }
    val next: () -> Unit = { if (canForward) scroll(1) else fetch?.invoke() }
    Row(Modifier.fillMaxWidth().height(46.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            onClick = back, enabled = canBack, modifier = Modifier.weight(1f)
                .then(if (canBack) Modifier.vrClickTarget("$id-previous", callbacks, back) else Modifier)
        ) { Text("上一屏", maxLines = 1) }
        TextButton(
            onClick = next, enabled = canForward || fetch != null, modifier = Modifier.weight(1f)
                .then(if (canForward || fetch != null) Modifier.vrClickTarget("$id-next", callbacks, next) else Modifier)
        ) { Text(if (!canForward && fetch != null) "加载更多" else "下一屏", maxLines = 1) }
    }
}

@Composable
private fun VrEmptyState(title: String, message: String, onRetry: () -> Unit, showRetry: Boolean = true, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("···", color = VrTextMuted, fontSize = 36.sp, lineHeight = 38.sp)
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(message, color = VrTextMuted, modifier = Modifier.padding(top = 6.dp, bottom = 14.dp))
            if (showRetry) OutlinedButton(onClick = onRetry) { BiliIcon(BiliGlyph.RETRY, tint = BiliPink); Spacer(Modifier.width(5.dp)); Text("重试") }
        }
    }
}

@Composable
private fun VrVideoCard(
    video: VrBiliVideo,
    callbacks: VrBiliCallbacks,
    compactMetadata: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
            .vrClickTarget("video-${video.id}", callbacks, onClick).clickable(onClick = onClick)
            .then(if (focused) Modifier.border(2.dp, Ice, RoundedCornerShape(14.dp)) else Modifier),
        colors = CardDefaults.cardColors(containerColor = VrPanel),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column {
            Box(
                Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                    .background(Brush.linearGradient(listOf(Color(0xFF343D5B), Color(0xFF202536)))),
            ) {
                if (!video.coverUrl.isNullOrBlank()) AsyncImage(
                    model = video.coverUrl, contentDescription = video.title,
                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                )
                if (video.isLive) Surface(
                    Modifier.align(Alignment.TopStart).padding(7.dp),
                    color = Color(0xFFD94E76), shape = RoundedCornerShape(7.dp),
                ) {
                    Row(Modifier.padding(horizontal = 7.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        BiliIcon(BiliGlyph.LIVE, Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("直播", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (video.duration.isNotBlank()) Surface(
                    Modifier.align(Alignment.BottomEnd).padding(6.dp),
                    color = Color.Black.copy(alpha = .78f), shape = RoundedCornerShape(4.dp),
                ) { Text(video.duration, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)) }
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = if (compactMetadata) 11.dp else 9.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    video.title, modifier = Modifier.fillMaxWidth(),
                    maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 20.sp, fontSize = 15.sp,
                )
                Row(Modifier.fillMaxWidth().padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        video.author.ifBlank { "未知UP主" }, color = VrTextMuted,
                        fontSize = 12.sp, lineHeight = 16.sp,
                        modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (video.views.isNotBlank()) {
                        Spacer(Modifier.width(4.dp))
                        Text("${video.views} 播放", color = VrTextMuted, fontSize = 11.sp, lineHeight = 16.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun VrBiliPlayerPage(state: VrBiliUiState, callbacks: VrBiliCallbacks, videoSurface: (@Composable (VrBiliVideo, Modifier) -> Unit)?) {
    val video = state.activeVideo ?: return
    val local = video.id.startsWith("content://")
    val commentsOpen = !local && state.commentsVisible
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black)
            .then(if (state.isVrMode) Modifier else Modifier.statusBarsPadding().navigationBarsPadding()),
    ) {
        val sideBySide = maxWidth > maxHeight || maxWidth >= 720.dp || state.isVrMode
        val shortScreen = maxHeight < 440.dp
        val showSideComments = sideBySide && commentsOpen
        val panelWidth = (maxWidth * .275f).coerceIn(186.dp, 392.dp)
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Color(0xFF121824), Color(0xFF1B2030))))
                    .padding(horizontal = if (state.isVrMode) 22.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = callbacks.onBack, modifier = Modifier.vrClickTarget("player-back", callbacks, callbacks.onBack)) {
                    BiliIcon(BiliGlyph.BACK, contentDescription = "返回")
                }
                Text(video.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = if (state.isVrMode) 19.sp else 16.sp)
                if (sideBySide && !local) TextButton(
                    onClick = callbacks.onToggleComments,
                    modifier = Modifier.vrClickTarget("player-comments-toggle", callbacks, callbacks.onToggleComments),
                ) {
                    BiliIcon(BiliGlyph.COMMENT, tint = if (commentsOpen) BiliPink else VrTextMuted, contentDescription = "评论窗口")
                    Spacer(Modifier.width(5.dp))
                    Text(if (commentsOpen) "收起评论" else "评论")
                }
                IconButton(onClick = callbacks.onToggleVr, modifier = Modifier.vrClickTarget("player-vr", callbacks, callbacks.onToggleVr)) {
                    BiliIcon(BiliGlyph.VR, contentDescription = "切换VR")
                }
            }
            Row(
                Modifier.fillMaxWidth().weight(1f).padding(horizontal = if (state.isVrMode) 18.dp else 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(if (showSideComments) 14.dp else 0.dp),
            ) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Box(
                        Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp)).background(Color(0xFF050505))
                            .border(1.dp, Color.White.copy(alpha = .09f), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (videoSurface != null) videoSurface(video, Modifier.fillMaxSize())
                        else Text("播放器尚未连接", color = VrTextMuted)
                    }
                    if (state.controlsVisible) {
                        Slider(
                            value = state.progress.coerceIn(0f, 1f),
                            onValueChange = callbacks.onSeek,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(if (shortScreen) 22.dp else 28.dp),
                            colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = BiliPink, activeTrackColor = BiliPink),
                        )
                        PlaybackStrip(state, callbacks, video, local, sideBySide)
                    }
                }
                if (showSideComments) {
                    VrBiliCommentsPanel(video, state.comments, callbacks, Modifier.width(panelWidth).fillMaxHeight())
                }
            }
            if (!sideBySide && commentsOpen) {
                VrBiliCommentsPanel(video, state.comments, callbacks,
                    Modifier.fillMaxWidth().weight(.72f).padding(horizontal = 10.dp, vertical = 4.dp))
            }
            VrBiliBottomDock(state.page, state.isVrMode, callbacks)
        }
    }
}

@Composable
private fun PlaybackStrip(
    state: VrBiliUiState,
    callbacks: VrBiliCallbacks,
    video: VrBiliVideo,
    local: Boolean,
    sideBySide: Boolean,
) {
    // Keep the primary controls anchored below the video and separate from comment scrolling.
    ControlRow {
        PlayerIconAction(if (state.isPlaying) "暂停" else "播放", if (state.isPlaying) BiliGlyph.PAUSE else BiliGlyph.PLAY,
            callbacks, "player-play", callbacks.onPlayPause, emphasized = true)
        if (state.isVrMode) {
            PlayerTextAction("后退", "5%", callbacks, "player-seek-back", { callbacks.onSeek((state.progress - .05f).coerceAtLeast(0f)) })
            PlayerTextAction("快进", "5%", callbacks, "player-seek-forward", { callbacks.onSeek((state.progress + .05f).coerceAtMost(1f)) })
        }
        PlayerIconAction(if (state.muted) "取消静音" else "静音", if (state.muted) BiliGlyph.VOLUME_OFF else BiliGlyph.VOLUME,
            callbacks, "player-mute", callbacks.onToggleMute, active = state.muted)
        if (!local && !sideBySide) PlayerIconAction(if (state.commentsVisible) "收起评论" else "评论",
            BiliGlyph.COMMENT, callbacks, "player-comment", callbacks.onToggleComments, active = state.commentsVisible)
        PlayerIconAction(if (state.playerSettingsVisible) "收起设置" else "更多设置", BiliGlyph.MORE,
            callbacks, "player-more", callbacks.onMorePlayerActions, active = state.playerSettingsVisible)
        PlayerTextAction("倍速", state.speedLabel, callbacks, "player-speed", callbacks.onChangeSpeed)
        if (!local) {
            PlayerTextAction("清晰度", state.qualityLabel, callbacks, "player-quality", callbacks.onChangeQuality)
            PlayerTextAction("弹幕", if (state.danmakuEnabled) "开" else "关", callbacks, "player-danmaku", callbacks.onToggleDanmaku, active = state.danmakuEnabled)
            PlayerIconAction("收藏", BiliGlyph.FAVORITE, callbacks, "player-favorite", { callbacks.onFavorite(video) })
            if (state.hasMoreParts) PlayerTextAction("下一P", state.partLabel, callbacks, "player-next-part", callbacks.onNextPart)
        }
    }
    if (state.playerSettingsVisible) {
        ControlRow {
            PlayerSettingButton("画面", state.projectionLabel, callbacks, "projection", selected = state.panorama) { callbacks.onCycleProjection() }
            PlayerSettingButton("立体", state.stereoLabel, callbacks, "stereo") { callbacks.onCycleStereo() }
            PlayerSettingButton("环境", state.environmentLabel, callbacks, "environment") { callbacks.onCycleEnvironment() }
            PlayerTextAction("本地", "选片", callbacks, "player-local", callbacks.onPickVideo)
            if (!local) {
                PlayerIconAction("稍后再看", BiliGlyph.WATCH_LATER, callbacks, "player-watch-later", { callbacks.onWatchLater(video) })
                PlayerIconAction("官网点赞 ↗", BiliGlyph.LIKE, callbacks, "player-like", { callbacks.onLike(video) })
                PlayerIconAction("分享", BiliGlyph.SHARE, callbacks, "player-share", { callbacks.onShare(video) })
                PlayerTextAction("打开官网", "↗", callbacks, "player-external", { callbacks.onOpenExternal(video) })
            }
        }
    }
}

@Composable
private fun ControlRow(content: @Composable RowScope.() -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

@Composable
private fun PlayerIconAction(
    label: String,
    glyph: BiliGlyph,
    callbacks: VrBiliCallbacks,
    id: String,
    action: () -> Unit,
    active: Boolean = false,
    emphasized: Boolean = false,
) {
    Column(
        Modifier.widthIn(min = if (emphasized) 54.dp else 48.dp).clip(RoundedCornerShape(12.dp))
            .background(if (active || emphasized) BiliPink.copy(alpha = if (active) .17f else .11f) else Color.Transparent)
            .vrClickTarget(id, callbacks, action).clickable(onClick = action)
            .padding(horizontal = 5.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BiliIcon(glyph, tint = if (active || emphasized) BiliPink else Color.White, contentDescription = label)
        Text(label, color = if (active || emphasized) BiliPink else VrTextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PlayerTextAction(
    label: String,
    value: String,
    callbacks: VrBiliCallbacks,
    id: String,
    action: () -> Unit,
    active: Boolean = false,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = action,
        enabled = enabled,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
        modifier = Modifier.height(46.dp).then(if (enabled) Modifier.vrClickTarget(id, callbacks, action) else Modifier),
        shape = RoundedCornerShape(14.dp),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
            contentColor = if (active) BiliPink else Color.White,
            disabledContentColor = VrTextMuted,
        ),
    ) {
        Text(label, fontSize = 11.sp)
        Spacer(Modifier.width(5.dp))
        Text(value, modifier = Modifier.widthIn(max = 130.dp), fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PlayerSettingButton(
    label: String,
    value: String,
    callbacks: VrBiliCallbacks,
    id: String,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
        modifier = Modifier.height(50.dp).vrClickTarget("player-setting-$id", callbacks, onClick),
        shape = RoundedCornerShape(16.dp),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
            contentColor = if (selected) BiliPink else Color.White,
        ),
    ) {
        Text(label, fontSize = 12.sp)
        Spacer(Modifier.width(7.dp))
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun VrBiliCommentsPanel(
    video: VrBiliVideo,
    load: VrBiliLoadState<List<VrBiliComment>>,
    callbacks: VrBiliCallbacks,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = Color(0xFF191F2D)),
        shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.1f)),
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BiliIcon(BiliGlyph.COMMENT, tint = BiliPink, contentDescription = "评论")
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text("评论", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                when (load) {
                    is VrBiliLoadState.Ready -> Text("${load.value.size}", color = VrTextMuted, fontSize = 12.sp)
                    else -> Unit
                }
            }
            Spacer(Modifier.height(5.dp))
            when (load) {
                VrBiliLoadState.Loading -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = BiliPink)
                }
                VrBiliLoadState.Empty -> CommentPanelMessage(
                    title = "暂无评论",
                    detail = "这条视频目前没有可显示的评论。",
                    modifier = Modifier.weight(1f),
                )
                is VrBiliLoadState.Failed -> Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    CommentPanelMessage(title = "评论加载失败", detail = load.message, modifier = Modifier.weight(1f))
                    ControlRow {
                        val goWeb = { callbacks.onOpenExternal(video) }
                        TextButton(onClick = goWeb, modifier = Modifier.vrClickTarget("comments-web", callbacks, goWeb)) {
                            Text("去官网查看 ↗", color = Ice, fontSize = 12.sp)
                        }
                        if (load.canRetry) {
                            val retry = { callbacks.onRetryComments(video) }
                            TextButton(onClick = retry, modifier = Modifier.vrClickTarget("comments-retry", callbacks, retry)) {
                                Text("重试")
                            }
                        }
                    }
                }
                is VrBiliLoadState.Ready -> if (load.value.isEmpty()) {
                    CommentPanelMessage(title = "暂无评论", detail = "这条视频目前没有可显示的评论。", modifier = Modifier.weight(1f))
                } else {
                    LazyColumn(state = listState, modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 8.dp)) {
                        items(load.value, key = { it.id }) { comment ->
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Brush.horizontalGradient(listOf(Color(0xFF222B3C), Color(0xFF1B2230)))).padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(comment.author.ifBlank { "用户" }, color = Color(0xFFB5C4E4), fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (comment.publishedAt.isNotBlank()) Text(comment.publishedAt, color = VrTextMuted, fontSize = 10.sp)
                                }
                                Text(comment.message, color = Color.White, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 6.dp))
                                if (comment.likes.isNotBlank()) Text("赞 ${comment.likes}", color = VrTextMuted, fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                    PageStepper(callbacks, "comments", listState.canScrollBackward, listState.canScrollForward, callbacks.onMoreComments) { direction ->
                        scope.launch { listState.animateScrollBy(listState.layoutInfo.viewportSize.height * .82f * direction) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentPanelMessage(title: String, detail: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 12.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text(detail, color = VrTextMuted, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 7.dp))
        }
    }
}








