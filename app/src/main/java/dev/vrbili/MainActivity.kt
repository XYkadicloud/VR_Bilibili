package dev.vrbili

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import dev.vrbili.ui.*
import dev.vrbili.vr.*
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val vm by lazy { ViewModelProvider(this)[BilibiliViewModel::class.java] }
    private lateinit var movie: Movie
    private lateinit var headset: Headset
    private val stick = VrUiStick()
    private val buttons = VrButtonOwnership()
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && uri.scheme == "content") {
            val name = runCatching {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull()
            vm.openLocal(uri.toString(), name ?: "本地视频")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this)
        val panel = ComposeView(this)
        root.addView(panel, -1, -1)
        setContentView(root)
        movie = Movie(this, vm)
        headset = Headset(this, root, panel, movie, vm)
        val callbacks = vm.callbacks(BilibiliViewModel.PlayerUiActions(
            togglePlay = movie::toggle, seek = movie::seek, changeSpeed = vm::cycleSpeed,
            morePlayerActions = vm::togglePlayerSettings, toggleVr = headset::toggle,
            recenter = headset::recenter, openWeb = ::openWeb,
            targetBoundsChanged = headset::target,
            spatialPanelBoundsChanged = headset::spatialPanel,
            login = { headset.close(); startActivity(Intent(this, LoginActivity::class.java)) },
            openExternal = { video -> webUrl(video)?.let(::openWeb) },
            pickVideo = { picker.launch(arrayOf("video/*")) },
            share = { video ->
                webUrl(video)?.let { url ->
                    val share = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, video.title + "\n" + url)
                    startActivity(Intent.createChooser(share, "分享视频链接"))
                }
            }
        ))
        panel.setContent {
            val state by vm.uiState.collectAsState()
            val main by vm.playback.collectAsState()
            val feed by vm.feedPlayback.collectAsState()
            val notice by vm.notice.collectAsState()
            val selected = when {
                state.activeVideo != null -> main
                state.feedMode -> feed
                else -> null
            }
            BackHandler(state.isVrMode || state.activeVideo != null || state.feedMode ||
                state.searchQuery.isNotEmpty() || state.page != VrBiliPage.HOME) { back() }
            LaunchedEffect(notice) {
                if (notice != null) { delay(3800); vm.announce(null) }
            }
            LaunchedEffect(state.page, state.activeVideo?.id, state.feedMode, state.isVrMode, state.cinemaMode, state.playerSettingsVisible) {
                buttons.changeOwner()
                headset.block()
            }
            movie.Bind(selected, state)
            SideEffect { headset.configure(state) }
            val density = if (state.isVrMode) Density(1.22f) else LocalDensity.current
            CompositionLocalProvider(LocalDensity provides density) {
                MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFFF77AA))) {
                    Box(Modifier.fillMaxSize()) {
                        val surface: @Composable (VrBiliVideo, Modifier) -> Unit = { video, modifier ->
                            movie.Screen(video, modifier, selected, state, headset)
                        }
                        when {
                            state.isVrMode -> VrBiliApp(state, callbacks, videoSurface = surface)
                            state.activeVideo != null || state.feedMode -> PhonePlayer(state, callbacks, surface)
                            else -> PhoneBrowse(state, callbacks)
                        }
                        notice?.let { message ->
                            Surface(Modifier.align(Alignment.BottomCenter).padding(14.dp, 76.dp),
                                shape = MaterialTheme.shapes.large, color = Color(0xF02A344C)) {
                                Text(message, Modifier.padding(14.dp), color = Color.White)
                            }
                        }
                    }
                }
            }
        }
        vm.initialize()
    }

    private fun webUrl(video: VrBiliVideo): String? {
        val id = VideoIds.parse(video.id)
        if (id == null) vm.announce("本地文件没有站内链接")
        return id?.let { "https://www.bilibili.com/video/" + it }
    }

    private fun openWeb(url: String) {
        val uri = Uri.parse(url)
        if (uri.scheme != "https" || uri.host?.endsWith(".bilibili.com") != true) return
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            .onFailure { vm.announce("未找到可打开哔哩哔哩的应用") }
    }

    private fun back() {
        val s = vm.uiState.value
        when {
            s.playerSettingsVisible && s.activeVideo != null -> vm.togglePlayerSettings()
            s.cinemaMode -> vm.toggleCinema()
            s.isVrMode -> headset.toggle()
            s.activeVideo != null -> vm.closePlayer()
            s.feedMode -> vm.setFeedMode(false)
            s.searchQuery.isNotBlank() || s.page != VrBiliPage.HOME -> vm.navigate(VrBiliPage.HOME)
            else -> finish()
        }
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK)) return super.dispatchGenericMotionEvent(event)
        if (stick.update(event.deviceId, event.getAxisValue(MotionEvent.AXIS_HAT_X),
                event.getAxisValue(MotionEvent.AXIS_HAT_Y), event.x, event.y, .42f)) {
            stick.key?.let { key ->
                dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
                dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
            }
        }
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val key = event.keyCode
        val s = vm.uiState.value
        val down = event.action == KeyEvent.ACTION_DOWN
        if (key in 19..23 || key in 96..110) {
            if (buttons.consume(event.deviceId, key, event.action, event.repeatCount,
                    localUi = true, canceled = event.isCanceled, downTime = event.downTime)) return true
            if (down) headset.block()
        }
        val feed = s.feedMode && s.activeVideo == null
        val command: () -> Unit = when (key) {
            KeyEvent.KEYCODE_BUTTON_A -> {
                if (s.isVrMode) { if (down && event.repeatCount == 0) headset.activateAim(); return true }
                return super.dispatchKeyEvent(KeyEvent(event.action, KeyEvent.KEYCODE_DPAD_CENTER))
            }
            KeyEvent.KEYCODE_DPAD_CENTER -> {
                if (s.isVrMode) { if (down && event.repeatCount == 0) headset.activateAim(); return true }
                return super.dispatchKeyEvent(event)
            }
            KeyEvent.KEYCODE_BUTTON_B -> ::back
            KeyEvent.KEYCODE_BUTTON_X -> { { if (s.activeVideo != null || feed) vm.toggleComments() } }
            KeyEvent.KEYCODE_BUTTON_R2 -> { { if (s.isVrMode) vm.toggleCinema() else headset.toggle() } }
            KeyEvent.KEYCODE_BUTTON_Y -> { { if (s.activeVideo != null) vm.togglePlayerSettings() else headset.toggle() } }
            KeyEvent.KEYCODE_BUTTON_SELECT -> headset::recenter
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> movie::toggle
            KeyEvent.KEYCODE_BUTTON_L1 -> { { if (feed) vm.feedPrevious() else movie.skip(-10000L) } }
            KeyEvent.KEYCODE_BUTTON_R1 -> { { if (feed) vm.feedNext() else movie.skip(10000L) } }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (feed) vm::feedNext else return super.dispatchKeyEvent(event)
            KeyEvent.KEYCODE_DPAD_UP -> if (feed) vm::feedPrevious else return super.dispatchKeyEvent(event)
            else -> return super.dispatchKeyEvent(event)
        }
        if (down && event.repeatCount == 0) command()
        return true
    }

    override fun onResume() { super.onResume(); movie.foreground = true; headset.resume(); vm.refreshAccount() }
    override fun onPause() { movie.pause(); headset.pause(); stick.reset(); super.onPause() }
    override fun onDestroy() { headset.close(); movie.release(); super.onDestroy() }
}

