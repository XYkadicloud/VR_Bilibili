package dev.vrbili.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val PhoneInk = Color(0xFF0E1016)
private val PhoneSheet = Color(0xFF191C25)
private val PhoneMuted = Color(0xFF979FAC)
private val PhonePink = Color(0xFFFF6295)

/** Phone playback has its own layout. VR surfaces are owned by the spatial workspace. */
@Composable
internal fun PhonePlayer(
    state: VrBiliUiState,
    c: VrBiliCallbacks,
    videoSurface: @Composable (VrBiliVideo, Modifier) -> Unit,
) {
    val feed = state.feedMode && state.activeVideo == null
    val video = state.activeVideo ?: (state.home as? VrBiliLoadState.Ready)?.value?.getOrNull(state.feedIndex)
    val back: () -> Unit = { if (feed) c.onFeedModeChanged(false) else c.onBack() }
    Column(Modifier.fillMaxSize().background(PhoneInk).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { BiliIcon(BiliGlyph.BACK, contentDescription = "返回") }
            Text(if (feed) "刷视频" else "正在播放", Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = c.onPickVideo) { Text("本地", color = PhoneMuted) }
            FilledTonalButton(onClick = c.onToggleVr, shape = RoundedCornerShape(24.dp), contentPadding = PaddingValues(12.dp, 8.dp)) {
                BiliIcon(BiliGlyph.VR, Modifier.size(18.dp), PhonePink)
                Spacer(Modifier.width(6.dp))
                Text("进入 VR", color = PhonePink)
            }
        }
        if (feed) {
            VrFeedPager(state.home, state, c, videoSurface, Modifier.weight(1f).padding(horizontal = 14.dp))
            Row(Modifier.fillMaxWidth().padding(14.dp, 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = c.onFeedPrevious, enabled = state.feedIndex > 0, modifier = Modifier.weight(1f)) { Text("上一条") }
                FilledTonalButton(onClick = c.onFeedNext, modifier = Modifier.weight(1f)) { Text("下一条") }
            }
        } else if (video != null) {
            BoxWithConstraints(Modifier.weight(1f)) {
                val landscape = maxWidth > maxHeight * 1.35f
                if (landscape) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(Modifier.weight(1.9f)) {
                            videoSurface(video, Modifier.fillMaxWidth().weight(1f).background(Color.Black))
                            PhoneTransport(state, c)
                        }
                        Column(Modifier.weight(1f).fillMaxHeight()) { PhoneDetails(video, state, c) }
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        videoSurface(video, Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black))
                        PhoneTransport(state, c)
                        PhoneDetails(video, state, c)
                    }
                }
            }
        } else Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("暂时没有视频", color = PhoneMuted)
        }
    }
}

@Composable
private fun PhoneTransport(s: VrBiliUiState, c: VrBiliCallbacks) {
    Column(Modifier.fillMaxWidth().background(PhoneSheet).padding(horizontal = 14.dp, vertical = 2.dp)) {
        Slider(value = s.progress.coerceIn(0f, 1f), onValueChange = c.onSeek,
            modifier = Modifier.fillMaxWidth().height(28.dp),
            colors = SliderDefaults.colors(thumbColor = PhonePink, activeTrackColor = PhonePink))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = c.onPlayPause) {
                BiliIcon(if (s.isPlaying) BiliGlyph.PAUSE else BiliGlyph.PLAY, tint = Color.White,
                    contentDescription = if (s.isPlaying) "暂停" else "播放")
            }
            TextButton(onClick = { c.onSeek((s.progress - .05f).coerceAtLeast(0f)) }) { Text("−5%", color = PhoneMuted) }
            TextButton(onClick = { c.onSeek((s.progress + .05f).coerceAtMost(1f)) }) { Text("+5%", color = PhoneMuted) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = c.onChangeSpeed) { Text(s.speedLabel, color = PhoneMuted) }
            IconButton(onClick = c.onMorePlayerActions) { BiliIcon(BiliGlyph.MORE, tint = PhoneMuted, contentDescription = "播放设置") }
        }
        if (s.playerSettingsVisible) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = c.onChangeQuality) { Text("画质 · " + s.qualityLabel) }
                TextButton(onClick = c.onToggleMute) { Text(if (s.muted) "取消静音" else "静音") }
                TextButton(onClick = c.onCycleProjection) { Text("VR · " + s.projectionLabel) }
                TextButton(onClick = c.onCycleStereo) { Text("片源 · " + s.stereoLabel) }
                TextButton(onClick = c.onToggleDanmaku) { Text(if (s.danmakuEnabled) "关闭弹幕" else "打开弹幕") }
                if (s.hasMoreParts) TextButton(onClick = c.onNextPart) { Text("下一分 P") }
            }
        }
    }
}

@Composable
private fun PhoneDetails(video: VrBiliVideo, s: VrBiliUiState, c: VrBiliCallbacks) {
    var tab by remember(video.id) { mutableIntStateOf(0) }
    val local = video.id.startsWith("content://")
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { tab = 0 }) { Text("简介", color = if (tab == 0) PhonePink else PhoneMuted, fontWeight = FontWeight.Bold) }
            if (!local) TextButton(onClick = { tab = 1; c.onRetryComments(video) }) {
                Text("评论", color = if (tab == 1) PhonePink else PhoneMuted, fontWeight = FontWeight.Bold)
            }
        }
        if (tab == 0) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp, 2.dp, 18.dp, 30.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item { Text(video.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 29.sp) }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(38.dp).clip(CircleShape).background(PhoneSheet), contentAlignment = Alignment.Center) {
                            BiliIcon(if (local) BiliGlyph.PLAY else BiliGlyph.PROFILE, tint = PhoneMuted)
                        }
                        Column(Modifier.padding(start = 10.dp).weight(1f)) {
                            Text(if (local) "本地文件" else video.author.ifBlank { "哔哩哔哩" }, color = Color.White, fontSize = 14.sp)
                            Text(if (local) "原始画质" else listOf(video.views.takeIf { it.isNotBlank() }?.plus("次观看"), video.duration).filterNotNull().joinToString(" · "),
                                color = PhoneMuted, fontSize = 11.sp)
                        }
                    }
                }
                if (!local) item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                        PhoneDetailAction("官网点赞", BiliGlyph.LIKE) { c.onLike(video) }
                        PhoneDetailAction("本机收藏", BiliGlyph.FAVORITE) { c.onFavorite(video) }
                        PhoneDetailAction("稍后再看", BiliGlyph.WATCH_LATER) { c.onWatchLater(video) }
                        PhoneDetailAction("分享", BiliGlyph.SHARE) { c.onShare(video) }
                    }
                }
                if (s.partLabel.isNotBlank()) item {
                    Surface(shape = RoundedCornerShape(14.dp), color = PhoneSheet) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(s.partLabel, Modifier.weight(1f), color = PhoneMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (s.hasMoreParts) TextButton(onClick = c.onNextPart) { Text("下一 P") }
                        }
                    }
                }
                if (video.subtitle.isNotBlank()) item { Text(video.subtitle, color = PhoneMuted, fontSize = 13.sp, lineHeight = 21.sp) }
                if (!local) item { TextButton(onClick = { c.onOpenExternal(video) }) { Text("在哔哩哔哩打开 ↗", color = PhoneMuted) } }
            }
        } else {
            when (val comments = s.comments) {
                VrBiliLoadState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = PhonePink) }
                is VrBiliLoadState.Ready -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp)) {
                    items(comments.value, key = { it.id }) {
                        Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
                            Text(it.author, color = PhoneMuted, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                            Text(it.message, Modifier.padding(vertical = 7.dp), color = Color.White, fontSize = 14.sp, lineHeight = 22.sp)
                            Text(it.publishedAt, color = PhoneMuted, fontSize = 11.sp)
                            HorizontalDivider(Modifier.padding(top = 16.dp), color = Color.White.copy(alpha = .06f))
                        }
                    }
                    item { TextButton(onClick = c.onMoreComments, modifier = Modifier.fillMaxWidth()) { Text("加载更多评论") } }
                }
                else -> Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (comments is VrBiliLoadState.Failed) comments.message else "暂时没有评论", color = PhoneMuted, fontSize = 13.sp)
                    Row {
                        TextButton(onClick = { c.onRetryComments(video) }) { Text("重试") }
                        TextButton(onClick = { c.onOpenExternal(video) }) { Text("去官网查看 ↗") }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhoneDetailAction(label: String, glyph: BiliGlyph, action: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = action).padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        BiliIcon(glyph, tint = PhoneMuted)
        Text(label, Modifier.padding(top = 7.dp), color = PhoneMuted, fontSize = 11.sp)
    }
}

