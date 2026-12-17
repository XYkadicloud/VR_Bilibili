package dev.vrbili

import android.app.Application
import android.content.SharedPreferences
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.vrbili.data.BilibiliApi
import dev.vrbili.data.BilibiliApiException
import dev.vrbili.data.VideoComment
import dev.vrbili.data.PlaySource
import dev.vrbili.data.VideoDetail
import dev.vrbili.data.VideoPage
import dev.vrbili.ui.VrBiliCallbacks
import dev.vrbili.ui.VrBiliCategory
import dev.vrbili.ui.VrBiliLoadState
import dev.vrbili.ui.VrBiliPage
import dev.vrbili.ui.VrBiliProfileSection
import dev.vrbili.ui.VrBiliUiState
import dev.vrbili.ui.VrBiliVideo
import dev.vrbili.ui.toVrBiliVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Coordinates the phone UI with the real public Bilibili endpoints. Watch history and favorites
 * here are device-local lists. They are not represented as synchronized Bilibili account data.
 */
class BilibiliViewModel(application: Application) : AndroidViewModel(application) {
    private val api = BilibiliApi()
    private val preferences: SharedPreferences = application.getSharedPreferences(
        PREFS_NAME,
        Application.MODE_PRIVATE,
    )
    private val knownVideos = linkedMapOf<String, VrBiliVideo>()
    private var requestedHomePage = 0
    private var loadingHomePage: Int? = null
    private var homeLoadJob: Job? = null
    private var categoryLoadJob: Job? = null
    private var searchJob: Job? = null
    private var openingVideoJob: Job? = null
    private var feedPlaybackJob: Job? = null
    private var partJob: Job? = null
    private var commentsJob: Job? = null
    private var accountJob: Job? = null
    private var homeRequestToken = 0L
    private var categoryRequestToken = 0L
    private var searchRequestToken = 0L
    private var searchRequestedPage = 0
    private var initialized = false
    private var commentPage = 0
    private var commentsFinished = false

    private val _uiState = MutableStateFlow(
        VrBiliUiState(
            home = VrBiliLoadState.Loading,
            history = VrBiliLoadState.Ready(readVideoList(KEY_HISTORY)),
            favorites = VrBiliLoadState.Ready(readVideoList(KEY_FAVORITES)),
            watchLater = VrBiliLoadState.Ready(readVideoList(KEY_WATCH_LATER)),
        ),
    )
    val uiState: StateFlow<VrBiliUiState> = _uiState.asStateFlow()

    private val _searchState = MutableStateFlow<VrBiliLoadState<List<VrBiliVideo>>>(VrBiliLoadState.Empty)
    val searchState: StateFlow<VrBiliLoadState<List<VrBiliVideo>>> = _searchState.asStateFlow()

    private val _playback = MutableStateFlow<PlaybackSession?>(null)
    val playback: StateFlow<PlaybackSession?> = _playback.asStateFlow()

    private val _feedPlayback = MutableStateFlow<PlaybackSession?>(null)
    val feedPlayback: StateFlow<PlaybackSession?> = _feedPlayback.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    /** Call once after the first Compose view appears. No fake cards are inserted while loading. */
    fun initialize() {
        if (initialized) return
        initialized = true
        loadHome(reset = true)
    }

    fun navigate(page: VrBiliPage) {
        stopPlayerTasks()
        searchJob?.cancel()
        searchRequestToken++
        _searchState.value = VrBiliLoadState.Empty
        _uiState.update {
            it.copy(
                page = page,
                feedMode = false,
                activeVideo = null,
                cinemaMode = false,
                searchQuery = "", searchResults = VrBiliLoadState.Empty,
                isPlaying = false,
            )
        }
        _playback.value = null
        feedPlaybackJob?.cancel()
        _feedPlayback.value = null
        when (page) {
            VrBiliPage.HOME -> if (_uiState.value.home !is VrBiliLoadState.Ready) loadHome(reset = true)
            VrBiliPage.CATEGORIES -> loadCategory(_uiState.value.selectedCategory)
            VrBiliPage.DYNAMIC -> loadDynamic()
            VrBiliPage.PROFILE -> refreshLocalProfile()
        }
    }

    fun selectCategory(category: VrBiliCategory) {
        _uiState.update { it.copy(page = VrBiliPage.CATEGORIES, selectedCategory = category) }
        loadCategory(category)
    }

    fun retry(page: VrBiliPage) {
        when (page) {
            VrBiliPage.HOME -> {
                val query = _uiState.value.searchQuery
                if (query.isBlank()) loadHome(reset = true) else search(query)
            }
            VrBiliPage.CATEGORIES -> loadCategory(_uiState.value.selectedCategory)
            VrBiliPage.DYNAMIC -> loadDynamic()
            VrBiliPage.PROFILE -> refreshLocalProfile()
        }
    }

    /** Loads another real popular-feed page when the vertical feed approaches its end. */
    fun loadNextHomePage() {
        val current = _uiState.value.home
        if (current !is VrBiliLoadState.Ready || current.value.isEmpty() || loadingHomePage != null) return
        val page = requestedHomePage + 1
        loadingHomePage = page
        val requestToken = ++homeRequestToken
        homeLoadJob = viewModelScope.launch {
            try {
                val fetched = api.popular(page = page, pageSize = PAGE_SIZE).map { it.toVrBiliVideo() }
                if (fetched.isEmpty()) return@launch
                rememberVideos(fetched)
                requestedHomePage = page
                _uiState.update { state ->
                    val old = (state.home as? VrBiliLoadState.Ready)?.value.orEmpty()
                    state.copy(home = VrBiliLoadState.Ready((old + fetched).distinctBy(VrBiliVideo::id)))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _notice.value = error.toUiMessage()
            } finally {
                if (homeRequestToken == requestToken) {
                    loadingHomePage = null
                    homeLoadJob = null
                }
            }
        }
    }

    /** Searches Bilibili's public video search endpoint without bypassing its access controls. */
    fun search(query: String) {
        val trimmed = query.trim()
        searchJob?.cancel()
        val requestToken = ++searchRequestToken
        searchRequestedPage = 0
        stopFeed()
        VideoIds.parse(trimmed)?.let { bvid ->
            _searchState.value = VrBiliLoadState.Empty
            _uiState.update { it.copy(searchQuery = "", searchResults = VrBiliLoadState.Empty, feedMode = false) }
            openVideo(knownVideos[bvid] ?: VrBiliVideo(id = bvid, title = bvid, aid = VideoIds.bv2av(bvid) ?: 0L))
            return
        }
        _uiState.update { it.copy(searchQuery = trimmed, page = VrBiliPage.HOME, feedMode = false) }
        if (trimmed.isBlank()) {
            _searchState.value = VrBiliLoadState.Empty
            _uiState.update { it.copy(searchResults = VrBiliLoadState.Empty) }
            _notice.value = null
            return
        }
        _notice.value = null
        _searchState.value = VrBiliLoadState.Loading
        _uiState.update { it.copy(searchResults = VrBiliLoadState.Loading) }
        searchJob = viewModelScope.launch {
            try {
                val results = api.searchVideos(trimmed, page = 1, pageSize = PAGE_SIZE).map { it.toVrBiliVideo() }
                if (requestToken != searchRequestToken) return@launch
                rememberVideos(results)
                searchRequestedPage = 1
                _searchState.value = if (results.isEmpty()) VrBiliLoadState.Empty else VrBiliLoadState.Ready(results)
                _uiState.update { it.copy(searchResults = _searchState.value) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (requestToken == searchRequestToken) {
                    _searchState.value = VrBiliLoadState.Failed(error.toUiMessage())
                    _uiState.update { it.copy(searchResults = _searchState.value) }
                }
            }
        }
    }

    /** Appends a page only while the current search query remains selected. */
    fun loadNextSearchPage() {
        val query = _uiState.value.searchQuery
        val current = _searchState.value
        if (query.isBlank() || current !is VrBiliLoadState.Ready || searchJob?.isActive == true) return
        val nextPage = searchRequestedPage + 1
        val requestToken = searchRequestToken
        searchJob = viewModelScope.launch {
            try {
                val results = api.searchVideos(query, page = nextPage, pageSize = PAGE_SIZE).map { it.toVrBiliVideo() }
                if (requestToken != searchRequestToken || query != _uiState.value.searchQuery) return@launch
                rememberVideos(results)
                searchRequestedPage = nextPage
                val previous = (_searchState.value as? VrBiliLoadState.Ready)?.value.orEmpty()
                _searchState.value = VrBiliLoadState.Ready((previous + results).distinctBy(VrBiliVideo::id))
                _uiState.update { it.copy(searchResults = _searchState.value) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (requestToken == searchRequestToken) _notice.value = error.toUiMessage()
            }
        }
    }

    /** Switches between the recommendation grid and the full-screen vertical swipe feed. */
    fun setFeedMode(enabled: Boolean) {
        val current = _uiState.value
        _uiState.update { it.copy(page = VrBiliPage.HOME, feedMode = enabled, cinemaMode = false, commentsVisible = true) }
        if (enabled) {
            startFeedPlayback(current.feedIndex)
        } else {
            feedPlaybackJob?.cancel()
            feedPlaybackJob = null
            _feedPlayback.value = null
        }
    }

    fun selectFeedPage(index: Int) {
        val home = _uiState.value.home as? VrBiliLoadState.Ready ?: return
        if (index !in home.value.indices) return
        commentsJob?.cancel()
        commentsJob = null
        commentPage = 0
        commentsFinished = false
        _uiState.update { it.copy(feedIndex = index, comments = VrBiliLoadState.Empty) }
        startFeedPlayback(index)
        if (index >= home.value.size - 4) loadNextHomePage()
    }

    fun feedPrevious() = selectFeedPage((_uiState.value.feedIndex - 1).coerceAtLeast(0))

    fun feedNext() {
        val videos = (_uiState.value.home as? VrBiliLoadState.Ready)?.value.orEmpty()
        if (_uiState.value.feedIndex < videos.lastIndex) selectFeedPage(_uiState.value.feedIndex + 1)
    }

    private fun stopPlayerTasks() {
        openingVideoJob?.cancel()
        partJob?.cancel()
        commentsJob?.cancel()
        commentPage = 0
        commentsFinished = false
    }

    private fun stopFeed() {
        feedPlaybackJob?.cancel()
        _feedPlayback.value = null
    }

    private fun VrBiliVideo.local() = id.startsWith("content://")

    fun openLocal(uri: String, title: String) {
        if (!uri.startsWith("content://")) {
            announce("请选择系统文件选择器中的视频。")
            return
        }
        stopPlayerTasks()
        stopFeed()
        val video = VrBiliVideo(id = uri, title = title.ifBlank { "本地视频" })
        val source = PlaySource(uri, emptyList(), 0, "原画", "local", "video/*", 0L)
        _uiState.update {
            it.copy(activeVideo = video, isPlaying = false, progress = 0f, controlsVisible = true,
                playerSettingsVisible = false, commentsVisible = false, comments = VrBiliLoadState.Empty,
                danmakuEnabled = false, partLabel = "", hasMoreParts = false, qualityLabel = "原画")
        }
        _playback.value = PlaybackSession(video = video, sources = listOf(source))
    }

    suspend fun danmaku(cid: Long): List<dev.vrbili.data.Danmaku> =
        if (cid > 0L) api.danmaku(cid) else emptyList()

    fun togglePlayerSettings() = _uiState.update { it.copy(playerSettingsVisible = !it.playerSettingsVisible) }

    fun toggleCinema() = _uiState.update {
        if (!it.isVrMode || (it.activeVideo == null && !it.feedMode)) it
        else it.copy(cinemaMode = !it.cinemaMode, playerSettingsVisible = false)
    }

    /** Both the swipe feed and full player can start from the list's CID without waiting for metadata. */
    private suspend fun resolveVideo(video: VrBiliVideo): PlaybackSession {
        val detail = if (video.cid > 0L) null else api.detail(video.id)
        val page = if (video.cid > 0L) VideoPage(1, video.cid, "", 0)
            else detail?.pages?.firstOrNull { it.cid > 0L }
                ?: throw BilibiliApiException("该视频没有可播放的分 P。")
        val card = (detail?.video?.toVrBiliVideo() ?: video).copy(cid = page.cid)
        val sources = api.playSource(card.id, page.cid, page = page.page)
        return PlaybackSession(card, detail, page, sources)
    }

    private fun displaySession(session: PlaybackSession) {
        _playback.value = session
        _uiState.update {
            it.copy(activeVideo = session.video,
                qualityLabel = session.sources.firstOrNull()?.qualityLabel ?: "自动",
                partLabel = session.page?.partTitle.orEmpty(),
                hasMoreParts = session.detail?.pages.orEmpty().size > 1)
        }
    }

    fun openVideo(video: VrBiliVideo) {
        if (video.local()) return openLocal(video.id, video.title)
        stopPlayerTasks()
        val cached = _feedPlayback.value?.takeIf { it.video.id == video.id && it.sources.isNotEmpty() }
        stopFeed()
        val selected = if (video.aid > 0L) video else video.copy(aid = VideoIds.bv2av(video.id) ?: 0L)
        _uiState.update {
            it.copy(activeVideo = selected, isPlaying = false, progress = 0f, controlsVisible = true,
                playerSettingsVisible = false, commentsVisible = true, comments = VrBiliLoadState.Loading,
                partLabel = "", hasMoreParts = false, qualityLabel = "自动")
        }
        _playback.value = cached ?: PlaybackSession(video = selected, isLoading = true)
        openingVideoJob = viewModelScope.launch {
            try {
                val session = cached ?: resolveVideo(selected)
                if (_uiState.value.activeVideo?.id != selected.id) return@launch
                displaySession(session)
                addToList(KEY_HISTORY, session.video)
                _uiState.update { it.copy(history = VrBiliLoadState.Ready(readVideoList(KEY_HISTORY))) }
                if (session.detail == null) fetchParts(session.video)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (_uiState.value.activeVideo?.id != selected.id) return@launch
                _playback.value = PlaybackSession(video = selected, error = error.toUiMessage())
            }
            if (_uiState.value.commentsVisible && commentPage == 0) loadComments()
        }
    }

    private fun fetchParts(video: VrBiliVideo) {
        partJob?.cancel()
        partJob = viewModelScope.launch {
            try {
                val detail = api.detail(video.id)
                val session = _playback.value ?: return@launch
                if (session.video.id != video.id) return@launch
                val page = detail.pages.firstOrNull { it.cid == session.page?.cid } ?: return@launch
                displaySession(session.copy(detail = detail, page = page))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // A metadata failure must not interrupt a source already playing.
                if (_uiState.value.activeVideo?.id == video.id) {
                    _uiState.update { it.copy(partLabel = "分P不可用") }
                }
            }
        }
    }

    fun closePlayer() {
        stopPlayerTasks()
        _playback.value = null
        _uiState.update { it.copy(activeVideo = null, cinemaMode = false, isPlaying = false, controlsVisible = true, playerSettingsVisible = false) }
        if (_uiState.value.feedMode) startFeedPlayback(_uiState.value.feedIndex)
    }

    fun openProfileSection(section: VrBiliProfileSection) {
        _uiState.update { it.copy(page = VrBiliPage.PROFILE, profileSection = section) }
        refreshLocalProfile()
    }

    fun toggleFavorite(video: VrBiliVideo) = toggleLocalList(KEY_FAVORITES, video)

    fun toggleWatchLater(video: VrBiliVideo) = toggleLocalList(KEY_WATCH_LATER, video)

    private fun currentCommentVideo(): VrBiliVideo? = _uiState.value.activeVideo ?: if (_uiState.value.feedMode) {
        (_uiState.value.home as? VrBiliLoadState.Ready)?.value?.getOrNull(_uiState.value.feedIndex)
    } else null

    fun toggleComments(video: VrBiliVideo? = currentCommentVideo()) {
        if (video == null || video.local()) return announce("本地文件没有 B 站评论。")
        val visible = !_uiState.value.commentsVisible
        _uiState.update { it.copy(commentsVisible = visible) }
        if (visible && commentPage == 0 && !_playback.value.isBusy()) loadComments(video)
    }

    private fun PlaybackSession?.isBusy() = this?.isLoading == true

    fun loadComments(video: VrBiliVideo? = null) {
        val active = currentCommentVideo() ?: return
        if (video != null && video.id != active.id) return
        requestComments(active, 1)
    }

    fun loadMoreComments() {
        val video = currentCommentVideo() ?: return
        if (commentsFinished) return announce("已经看到最后一条评论。")
        requestComments(video, commentPage + 1)
    }

    private fun requestComments(video: VrBiliVideo, page: Int) {
        if (commentsJob?.isActive == true || video.local()) return
        if (video.aid <= 0L) {
            _uiState.update { it.copy(comments = VrBiliLoadState.Failed("缺少评论编号，暂时无法读取评论。", false)) }
            return
        }
        if (page == 1) _uiState.update { it.copy(comments = VrBiliLoadState.Loading) }
        commentsJob = viewModelScope.launch {
            try {
                val more = api.comments(video.aid, page).map { it.toVrBiliComment() }
                if (currentCommentVideo()?.id != video.id) return@launch
                commentPage = page
                commentsFinished = more.size < COMMENTS_PAGE_SIZE
                _uiState.update { state ->
                    val previous = if (page == 1) emptyList()
                        else (state.comments as? VrBiliLoadState.Ready)?.value.orEmpty()
                    val all = (previous + more).distinctBy { it.id }
                    state.copy(comments = if (all.isEmpty()) VrBiliLoadState.Empty else VrBiliLoadState.Ready(all))
                }
                if (page > 1 && more.isEmpty()) announce("已经看到最后一条评论。")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (currentCommentVideo()?.id != video.id) return@launch
                if (page == 1) _uiState.update { it.copy(comments = VrBiliLoadState.Failed(error.toUiMessage())) }
                else announce(error.toUiMessage())
            }
        }
    }

    fun cycleSpeed() {
        val values = listOf("0.75×", "1.0×", "1.25×", "1.5×", "2.0×")
        val current = _uiState.value.speedLabel
        val next = values[(values.indexOf(current).coerceAtLeast(0) + 1) % values.size]
        _uiState.update { it.copy(speedLabel = next) }
    }

    fun toggleMuted() = _uiState.update { it.copy(muted = !it.muted) }

    fun cycleProjection() = _uiState.update {
        val next = when (it.projectionLabel) {
            "平面" -> "180°"
            "180°" -> "360°"
            else -> "平面"
        }
        it.copy(projectionLabel = next, panorama = next != "平面")
    }

    fun cycleStereo() = _uiState.update {
        val values = listOf("单眼", "左右", "上下")
        val current = values.indexOf(it.stereoLabel).coerceAtLeast(0)
        it.copy(stereoLabel = values[(current + 1) % values.size])
    }

    fun cycleEnvironment() = _uiState.update {
        it.copy(environmentLabel = if (it.environmentLabel == "影院") "纯黑" else "影院")
    }

    fun cycleDanmaku() {
        if (_uiState.value.activeVideo?.local() == true) return announce("本地文件没有 B 站弹幕。")
        _uiState.update { it.copy(danmakuEnabled = !it.danmakuEnabled) }
    }

    fun nextPart() {
        val session = _playback.value ?: return
        val pages = session.detail?.pages.orEmpty()
        if (pages.size < 2) return
        val current = pages.indexOfFirst { it.cid == session.page?.cid }
        changeSource(session, pages[(current + 1) % pages.size], session.sources.firstOrNull()?.quality ?: 80)
    }

    fun cycleQuality() {
        val session = _playback.value ?: return
        if (session.video.local()) return announce("本地视频使用原始清晰度。")
        val page = session.page ?: return
        val qualities = listOf(80, 64, 32, 16)
        val current = session.sources.firstOrNull()?.quality ?: return
        changeSource(session, page, qualities[(qualities.indexOf(current) + 1) % qualities.size])
    }

    private fun changeSource(session: PlaybackSession, page: VideoPage, quality: Int) {
        openingVideoJob?.cancel()
        openingVideoJob = viewModelScope.launch {
            try {
                val sources = api.playSource(session.video.id, page.cid, quality, page.page)
                val current = _playback.value ?: return@launch
                if (current.video.id != session.video.id || current.page?.cid != session.page?.cid) return@launch
                val changedPart = current.page?.cid != page.cid
                if (changedPart) _uiState.update { it.copy(progress = 0f) }
                if (quality != sources.firstOrNull()?.quality) announce("该清晰度不可用，已使用实际返回的画质。")
                displaySession(current.copy(video = current.video.copy(cid = page.cid), page = page, sources = sources))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                announce(error.toUiMessage())
            }
        }
    }

    fun loadMore() {
        if (_uiState.value.searchQuery.isNotBlank()) loadNextSearchPage() else loadNextHomePage()
    }

    fun setPlaybackProgress(progress: Float, playing: Boolean) {
        _uiState.update { it.copy(progress = progress.coerceIn(0f, 1f), isPlaying = playing) }
    }

    fun updatePlayback(videoId: String, playing: Boolean, progress: Float) {
        _uiState.update { state ->
            if (state.activeVideo?.id != videoId) state
            else state.copy(isPlaying = playing, progress = progress.coerceIn(0f, 1f))
        }
    }

    fun setVrEnabled(enabled: Boolean) {
        _uiState.update { it.copy(isVrMode = enabled, cinemaMode = false) }
    }

    fun announce(message: String?) {
        _notice.value = message
    }

    fun refreshAccount() {
        if (accountJob?.isActive == true) return
        val session = android.webkit.CookieManager.getInstance().getCookie("https://www.bilibili.com").orEmpty()
        if (!session.contains("SESSDATA=")) {
            _uiState.update { it.copy(profileName = null) }
            return
        }
        accountJob = viewModelScope.launch {
            try {
                val name = api.accountName()
                _uiState.update { it.copy(profileName = name) }
            } catch (_: Exception) {
                _uiState.update { it.copy(profileName = null) }
            }
        }
    }

    /** Adapts this state owner to the Compose UI contract; platform player actions stay in Activity. */
    fun callbacks(actions: PlayerUiActions = PlayerUiActions()): VrBiliCallbacks = VrBiliCallbacks(
        onNavigate = ::navigate,
        onCategorySelected = ::selectCategory,
        onRetry = { if (it == VrBiliPage.DYNAMIC) actions.openWeb("https://t.bilibili.com/") else retry(it) },
        onSearch = ::search,
        onFeedModeChanged = ::setFeedMode,
        onFeedPageChanged = ::selectFeedPage,
        onFeedPrevious = ::feedPrevious,
        onFeedNext = ::feedNext,
        onOpenVideo = ::openVideo,
        onBack = ::closePlayer,
        onPlayPause = actions.togglePlay,
        onSeek = actions.seek,
        onLike = { if (it.local()) announce("本地视频无法点赞。") else actions.openWeb("https://m.bilibili.com/video/${it.id}/") },
        onFavorite = ::toggleFavorite,
        onShare = { if (it.local()) announce("仅支持分享 B 站视频链接。") else actions.share(it) },
        onComment = { toggleComments(it) },
        onToggleComments = { toggleComments() },
        onRetryComments = ::loadComments,
        onChangeSpeed = actions.changeSpeed,
        onMorePlayerActions = actions.morePlayerActions,
        onCycleProjection = ::cycleProjection,
        onCycleStereo = ::cycleStereo,
        onCycleEnvironment = ::cycleEnvironment,
        onToggleMute = ::toggleMuted,
        onOpenExternal = { if (it.local()) announce("本地文件没有 B 站链接。") else actions.openExternal(it) },
        onOpenProfileSection = ::openProfileSection,
        onToggleVr = actions.toggleVr,
        onRecenter = actions.recenter,
        onDwellClick = actions.dwellClick,
        onTargetBoundsChanged = actions.targetBoundsChanged,
        onSpatialPanelBoundsChanged = actions.spatialPanelBoundsChanged,
        onToggleCinema = ::toggleCinema,
        onVideoSurfaceBoundsChanged = actions.videoSurfaceBoundsChanged,
        onLogin = actions.login,
        onWatchLater = ::toggleWatchLater,
        onChangeQuality = ::cycleQuality,
        onToggleDanmaku = ::cycleDanmaku,
        onPickVideo = actions.pickVideo,
        onNextPart = ::nextPart,
        onLoadMore = ::loadMore,
        onMoreComments = ::loadMoreComments,
    )

    private fun loadHome(reset: Boolean) {
        if (loadingHomePage != null && !reset) return
        homeLoadJob?.cancel()
        loadingHomePage = null
        val page = if (reset) 1 else requestedHomePage + 1
        loadingHomePage = page
        val requestToken = ++homeRequestToken
        homeLoadJob = viewModelScope.launch {
            if (reset) {
                requestedHomePage = 0
                _uiState.update { it.copy(home = VrBiliLoadState.Loading) }
            }
            try {
                val fetched = api.popular(page = page, pageSize = PAGE_SIZE).map { it.toVrBiliVideo() }
                rememberVideos(fetched)
                requestedHomePage = page
                _uiState.update { state ->
                    val previous = if (reset) emptyList() else (state.home as? VrBiliLoadState.Ready)?.value.orEmpty()
                    state.copy(home = if (fetched.isEmpty() && previous.isEmpty()) {
                        VrBiliLoadState.Empty
                    } else {
                        VrBiliLoadState.Ready((previous + fetched).distinctBy(VrBiliVideo::id))
                    }).let { updated ->
                        if (state.selectedCategory == VrBiliCategory.RECOMMEND) {
                            updated.copy(category = updated.home)
                        } else updated
                    }
                }
                if (_uiState.value.feedMode) startFeedPlayback(_uiState.value.feedIndex)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _uiState.update { state ->
                    val previous = if (reset) emptyList() else (state.home as? VrBiliLoadState.Ready)?.value.orEmpty()
                    state.copy(
                        home = if (previous.isEmpty()) VrBiliLoadState.Failed(error.toUiMessage())
                        else VrBiliLoadState.Ready(previous),
                    ).let { updated ->
                        if (state.selectedCategory == VrBiliCategory.RECOMMEND) {
                            updated.copy(category = updated.home)
                        } else updated
                    }
                }
            } finally {
                if (homeRequestToken == requestToken) {
                    loadingHomePage = null
                    homeLoadJob = null
                }
            }
        }
    }

    private fun loadCategory(category: VrBiliCategory) {
        categoryLoadJob?.cancel()
        val requestToken = ++categoryRequestToken
        if (category == VrBiliCategory.RECOMMEND) {
            val home = _uiState.value.home
            if (home is VrBiliLoadState.Ready) {
                _uiState.update { it.copy(category = VrBiliLoadState.Ready(home.value)) }
            } else {
                _uiState.update { it.copy(category = VrBiliLoadState.Loading) }
                loadHome(reset = true)
            }
            return
        }
        _uiState.update {
            it.copy(category = VrBiliLoadState.Loading)
        }
        val regionId = category.toRegionIdOrNull()
        if (regionId == null) {
            _uiState.update { it.copy(category = VrBiliLoadState.Failed("这个频道没有配置对应的 Bilibili 分区。")) }
            return
        }
        categoryLoadJob = viewModelScope.launch {
            try {
                val results = api.regionVideos(regionId, page = 1, pageSize = PAGE_SIZE).map { it.toVrBiliVideo() }
                if (requestToken != categoryRequestToken || _uiState.value.selectedCategory != category) return@launch
                rememberVideos(results)
                _uiState.update { state ->
                    state.copy(category = if (results.isEmpty()) VrBiliLoadState.Empty else VrBiliLoadState.Ready(results))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (requestToken == categoryRequestToken && _uiState.value.selectedCategory == category) {
                    _uiState.update { it.copy(category = VrBiliLoadState.Failed(error.toUiMessage())) }
                }
            }
        }
    }

    private fun loadDynamic() {
        _uiState.update {
            it.copy(dynamic = VrBiliLoadState.Failed("请在 B 站动态页登录后查看关注的更新。", canRetry = true))
        }
    }

    private fun refreshLocalProfile() {
        _uiState.update {
            it.copy(
                history = VrBiliLoadState.Ready(readVideoList(KEY_HISTORY)),
                favorites = VrBiliLoadState.Ready(readVideoList(KEY_FAVORITES)),
                watchLater = VrBiliLoadState.Ready(readVideoList(KEY_WATCH_LATER)),
            )
        }
    }

    private fun toggleLocalList(key: String, video: VrBiliVideo) {
        if (video.local()) return announce("本地文件不加入 B 站视频列表。")
        val current = readVideoList(key)
        val next = if (current.any { it.id == video.id }) {
            current.filterNot { it.id == video.id }
        } else {
            listOf(video) + current
        }.take(MAX_SAVED_VIDEOS)
        writeVideoList(key, next)
        refreshLocalProfile()
        _notice.value = if (key == KEY_FAVORITES) "已更新本机收藏列表（未同步到 Bilibili 账号）。" else "已更新本机稍后再看列表。"
    }

    private fun addToList(key: String, video: VrBiliVideo) {
        val current = readVideoList(key)
        writeVideoList(key, (listOf(video) + current.filterNot { it.id == video.id }).take(MAX_SAVED_VIDEOS))
    }

    private fun rememberVideos(videos: List<VrBiliVideo>) {
        videos.forEach { knownVideos[it.id] = it }
    }

    private fun startFeedPlayback(index: Int) {
        if (!_uiState.value.feedMode || _uiState.value.activeVideo != null) return
        val videos = (_uiState.value.home as? VrBiliLoadState.Ready)?.value ?: return
        val video = videos.getOrNull(index) ?: return
        if (_feedPlayback.value?.video?.id == video.id &&
            (_feedPlayback.value?.isLoading == true || _feedPlayback.value?.sources?.isNotEmpty() == true)
        ) return

        feedPlaybackJob?.cancel()
        feedPlaybackJob = viewModelScope.launch {
            _feedPlayback.value = PlaybackSession(video = video, isLoading = true)
            try {
                val session = resolveVideo(video)
                if (!_uiState.value.feedMode || _uiState.value.feedIndex != index || _uiState.value.activeVideo != null) return@launch
                _feedPlayback.value = session
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (_uiState.value.feedMode && _uiState.value.feedIndex == index) {
                    _feedPlayback.value = PlaybackSession(video = video, error = error.toUiMessage())
                }
            }
        }
    }

    private fun readVideoList(key: String): List<VrBiliVideo> {
        val raw = preferences.getString(key, null) ?: return emptyList()
        return try {
            val json = JSONArray(raw)
            buildList(minOf(json.length(), MAX_SAVED_VIDEOS)) {
                for (index in 0 until minOf(json.length(), MAX_SAVED_VIDEOS)) {
                    val item = json.optJSONObject(index) ?: continue
                    val id = item.optString("id")
                    val title = item.optString("title")
                    if (id.isBlank() || title.isBlank()) continue
                    add(
                        VrBiliVideo(
                            id = id,
                            title = title,
                            aid = item.optLong("aid"),
                            cid = item.optLong("cid"),
                            coverUrl = item.optString("coverUrl").takeIf(String::isNotBlank),
                            author = item.optString("author"),
                            duration = item.optString("duration"),
                            views = item.optString("views"),
                            comments = item.optString("comments"),
                            subtitle = item.optString("subtitle"),
                        ),
                    )
                }
            }.also(::rememberVideos)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeVideoList(key: String, videos: List<VrBiliVideo>) {
        val json = JSONArray()
        videos.take(MAX_SAVED_VIDEOS).forEach { video ->
            json.put(
                JSONObject()
                    .put("id", video.id)
                    .put("aid", video.aid)
                    .put("cid", video.cid)
                    .put("title", video.title)
                    .put("coverUrl", video.coverUrl ?: "")
                    .put("author", video.author)
                    .put("duration", video.duration)
                    .put("views", video.views)
                    .put("comments", video.comments)
                    .put("subtitle", video.subtitle),
            )
        }
        preferences.edit().putString(key, json.toString()).apply()
    }

    private fun Exception.toUiMessage(): String = when (this) {
        is BilibiliApiException -> message ?: "Bilibili 请求失败。"
        else -> message?.takeIf(String::isNotBlank) ?: "发生未知错误，请稍后重试。"
    }

    private fun VrBiliCategory.toRegionIdOrNull(): Int? = when (this) {
        VrBiliCategory.RECOMMEND -> null
        VrBiliCategory.ANIMATION -> 1
        VrBiliCategory.FILM -> 181
        VrBiliCategory.GAME -> 4
        VrBiliCategory.TECH -> 188
        VrBiliCategory.LIFE -> 160
        VrBiliCategory.MUSIC -> 3
    }

    data class PlaybackSession(
        val video: VrBiliVideo,
        val detail: VideoDetail? = null,
        val page: VideoPage? = null,
        val sources: List<PlaySource> = emptyList(),
        val isLoading: Boolean = false,
        val error: String? = null,
    )

    data class PlayerUiActions(
        val togglePlay: () -> Unit = {},
        val seek: (Float) -> Unit = {},
        val share: (VrBiliVideo) -> Unit = {},
        val toggleVr: () -> Unit = {},
        val recenter: () -> Unit = {},
        val changeSpeed: () -> Unit = {},
        val morePlayerActions: () -> Unit = {},
        val openExternal: (VrBiliVideo) -> Unit = {},
        val pickVideo: () -> Unit = {},
        val openWeb: (String) -> Unit = {},
        val dwellClick: (Float, Float) -> Unit = { _, _ -> },
        val targetBoundsChanged: (String, androidx.compose.ui.geometry.Rect?, (() -> Unit)?) -> Unit = { _, _, _ -> },
        val videoSurfaceBoundsChanged: (androidx.compose.ui.geometry.Rect?) -> Unit = {},
        val spatialPanelBoundsChanged: (String, androidx.compose.ui.geometry.Rect?) -> Unit = { _, _ -> },
        val login: () -> Unit = {},
    )

    private fun VideoComment.toVrBiliComment(): dev.vrbili.ui.VrBiliComment =
        dev.vrbili.ui.VrBiliComment(
            id = rpid.toString(),
            author = author,
            message = message,
            publishedAt = if (publishedAtSeconds > 0L) {
                android.text.format.DateUtils.getRelativeTimeSpanString(
                    publishedAtSeconds * 1_000L,
                    System.currentTimeMillis(),
                    android.text.format.DateUtils.MINUTE_IN_MILLIS,
                ).toString()
            } else "",
            likes = likes.toString(),
        )

    companion object {
        private const val PREFS_NAME = "vrbili_local_library"
        private const val KEY_HISTORY = "history"
        private const val KEY_FAVORITES = "favorites"
        private const val KEY_WATCH_LATER = "watch_later"
        private const val MAX_SAVED_VIDEOS = 50
        private const val PAGE_SIZE = 50
        private const val COMMENTS_PAGE_SIZE = 20
    }
}
