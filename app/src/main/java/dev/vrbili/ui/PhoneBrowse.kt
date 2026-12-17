package dev.vrbili.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage

private val PhoneBackground = Color(0xFF0E1016)
private val PhonePanel = Color(0xFF191D27)
private val PhonePink = Color(0xFFFF6295)
private val PhoneMuted = Color(0xFF979FAC)

/**
 * Phone adaptation of PiliBabel/PiliPlus's recommendation grid and floating-navigation pattern.
 * The dock keeps its 64dp height, 16dp horizontal margin and 8dp lower margin.
 * Sources, GPL-3.0-only, revision 7d4b92a657d35dae2648810948bf2defd221f946:
 * lib/pages/rcmd/view.dart and lib/common/widgets/floating_navigation_bar.dart.
 * Widget code is adapted to the existing Compose state and callbacks without Flutter dependencies.
 */
@Composable
internal fun PhoneBrowse(state: VrBiliUiState, c: VrBiliCallbacks) {
    val search = state.searchQuery.isNotBlank()
    val profile = !search && state.page == VrBiliPage.PROFILE
    val dynamic = !search && state.page == VrBiliPage.DYNAMIC
    val source = when {
        search -> state.searchResults
        state.page == VrBiliPage.CATEGORIES -> state.category
        profile -> when (state.profileSection) {
            VrBiliProfileSection.HISTORY -> state.history
            VrBiliProfileSection.FAVORITES -> state.favorites
            VrBiliProfileSection.WATCH_LATER -> state.watchLater
        }
        dynamic -> state.dynamic
        else -> state.home
    }
    val videos = (source as? VrBiliLoadState.Ready)?.value.orEmpty()
    val grid = rememberLazyGridState()
    LaunchedEffect(state.page, state.selectedCategory, state.profileSection, state.searchQuery) {
        grid.scrollToItem(0)
    }
    Box(Modifier.fillMaxSize().background(PhoneBackground)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            PhoneHeader(state, c)
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val columns = when {
                    maxWidth >= 1100.dp -> 5
                    maxWidth >= 840.dp -> 4
                    maxWidth >= 620.dp -> 3
                    else -> 2
                }
                val showHero = !profile && !search && !dynamic && videos.isNotEmpty()
                val cards = if (showHero) videos.drop(1) else videos
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = grid,
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 116.dp),
                ) {
                    if (profile) item(span = { GridItemSpan(maxLineSpan) }) {
                        PhoneProfile(state, c)
                    }
                    if (!profile && !dynamic && !search) item(span = { GridItemSpan(maxLineSpan) }) {
                        PhoneCategories(state, c)
                    }
                    if (showHero) item(key = "featured", span = { GridItemSpan(maxLineSpan) }) {
                        PhoneHero(videos.first(), columns > 2, c)
                    }
                    if (dynamic) {
                        item(span = { GridItemSpan(maxLineSpan) }) { PhoneDynamic(c) }
                    } else {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(when {
                                        search -> "搜索结果"
                                        profile -> when (state.profileSection) {
                                            VrBiliProfileSection.HISTORY -> "最近看过"
                                            VrBiliProfileSection.FAVORITES -> "我的收藏"
                                            VrBiliProfileSection.WATCH_LATER -> "稍后再看"
                                        }
                                        state.page == VrBiliPage.CATEGORIES -> state.selectedCategory.label
                                        else -> "正在流行"
                                    }, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                                    if (search) Text("“${state.searchQuery}”", color = PhoneMuted,
                                        fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 3.dp))
                                }
                                if (!profile) IconButton(onClick = { c.onRetry(state.page) }) {
                                    BiliIcon(BiliGlyph.RETRY, tint = PhoneMuted, contentDescription = "刷新内容")
                                }
                            }
                        }
                        when (source) {
                            VrBiliLoadState.Loading -> item(span = { GridItemSpan(maxLineSpan) }) {
                                Box(Modifier.fillMaxWidth().height(170.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(Modifier.size(28.dp), color = PhonePink, strokeWidth = 2.dp)
                                }
                            }
                            is VrBiliLoadState.Failed -> item(span = { GridItemSpan(maxLineSpan) }) {
                                PhoneEmpty("暂时无法加载", source.message,
                                    if (source.canRetry) "重新加载" else null) { c.onRetry(state.page) }
                            }
                            else -> if (videos.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                                PhoneEmpty(
                                    if (profile) "这里还没有视频" else "暂无内容",
                                    if (profile) when (state.profileSection) {
                                        VrBiliProfileSection.HISTORY -> "观看过的视频会保存在本机。"
                                        VrBiliProfileSection.FAVORITES -> "在播放页收藏的视频会保存在本机。"
                                        VrBiliProfileSection.WATCH_LATER -> "在视频卡片上点击加号，留到以后再看。"
                                    } else if (search) "试试更短的关键词，或直接粘贴 BV 号与视频链接。" else "稍后刷新看看。",
                                )
                            }
                        }
                        items(cards, key = { it.id }) { video -> PhoneVideoCard(video, c) }
                        if (videos.isNotEmpty() && !profile &&
                            (search || state.page == VrBiliPage.HOME || state.selectedCategory == VrBiliCategory.RECOMMEND)) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                TextButton(onClick = c.onLoadMore, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                                    Text("加载更多", color = PhoneMuted)
                                }
                            }
                        }
                    }
                }
            }
        }
        PhoneDock(state, c, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun PhoneHeader(state: VrBiliUiState, c: VrBiliCallbacks) {
    var query by remember(state.searchQuery) { mutableStateOf(state.searchQuery) }
    val keyboard = LocalSoftwareKeyboardController.current
    val submit = { keyboard?.hide(); c.onSearch(query) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().height(62.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                BiliIcon(BiliGlyph.VR, Modifier.size(30.dp), PhonePink, "VR哔哩")
                Text("哔哩空间", color = Color.White, fontSize = 24.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
            }
            Surface(onClick = c.onToggleVr, color = PhonePink, shape = RoundedCornerShape(14.dp)) {
                Row(Modifier.height(42.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    BiliIcon(BiliGlyph.VR, Modifier.size(19.dp), PhoneBackground)
                    Text("进入 VR", color = PhoneBackground, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BasicTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                modifier = Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(14.dp)).background(PhonePanel),
                textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(PhonePink),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                decorationBox = { inner ->
                    Row(Modifier.fillMaxSize().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        BiliIcon(BiliGlyph.SEARCH, Modifier.size(19.dp), PhoneMuted)
                        Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            if (query.isEmpty()) Text("搜索视频、BV 号或链接", color = PhoneMuted, fontSize = 13.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            inner()
                        }
                        if (query.isNotEmpty()) TextButton(onClick = submit) {
                            Text("搜索", color = PhonePink, fontSize = 13.sp)
                        }
                    }
                },
            )
            IconButton(onClick = c.onPickVideo, modifier = Modifier.size(46.dp)) {
                BiliIcon(BiliGlyph.WATCH_LATER, tint = PhoneMuted, contentDescription = "打开本地视频")
            }
        }
        if (state.searchQuery.isNotBlank()) TextButton(onClick = { query = ""; c.onSearch("") }) {
            Text("退出搜索", color = PhoneMuted, fontSize = 12.sp)
        } else Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun PhoneCategories(state: VrBiliUiState, c: VrBiliCallbacks) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        VrBiliCategory.entries.forEach { category ->
            val selected = if (state.page == VrBiliPage.HOME) category == VrBiliCategory.RECOMMEND
                else state.selectedCategory == category
            Text(category.label, color = if (selected) PhoneBackground else PhoneMuted,
                fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.clip(RoundedCornerShape(12.dp))
                    .background(if (selected) Color(0xFFE8EAF0) else PhonePanel)
                    .clickable { if (category == VrBiliCategory.RECOMMEND) c.onNavigate(VrBiliPage.HOME)
                        else c.onCategorySelected(category) }.padding(horizontal = 16.dp, vertical = 13.dp))
        }
    }
}

@Composable
private fun PhoneHero(video: VrBiliVideo, wide: Boolean, c: VrBiliCallbacks) {
    Box(Modifier.fillMaxWidth().aspectRatio(if (wide) 2.9f else 1.55f)
        .clip(RoundedCornerShape(20.dp)).background(PhonePanel).clickable { c.onOpenVideo(video) }) {
        AsyncImage(video.coverUrl, video.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
            Color.Black.copy(alpha = .04f), Color.Black.copy(alpha = .08f), Color.Black.copy(alpha = .90f),
        ))))
        Row(Modifier.align(Alignment.TopStart).padding(14.dp).clip(RoundedCornerShape(6.dp))
            .background(PhoneBackground.copy(alpha = .72f)).padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(5.dp).background(PhonePink, CircleShape))
            Text("热门精选", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Medium)
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(18.dp)) {
            Text(video.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (wide) 23.sp else 21.sp,
                lineHeight = 28.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(listOf(video.author, video.views.takeIf { it.isNotBlank() }?.let { "$it 次播放" }.orEmpty())
                    .filter(String::isNotBlank).joinToString("  ·  "),
                    color = Color(0xFFCED1D9), fontSize = 11.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                BiliIcon(BiliGlyph.PLAY, Modifier.size(21.dp), PhonePink)
            }
        }
    }
}

@Composable
private fun PhoneVideoCard(video: VrBiliVideo, c: VrBiliCallbacks) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { c.onOpenVideo(video) }) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(RoundedCornerShape(12.dp)).background(PhonePanel)) {
            AsyncImage(video.coverUrl, video.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .52f)),
                startY = 65f)))
            Row(Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (video.views.isNotBlank()) {
                    BiliIcon(BiliGlyph.PLAY, Modifier.size(11.dp), Color.White)
                    Text(video.views, color = Color.White, fontSize = 10.sp, modifier = Modifier.weight(1f).padding(start = 3.dp))
                } else Spacer(Modifier.weight(1f))
                Text(video.duration, color = Color.White, fontSize = 10.sp)
            }
        }
        Text(video.title, color = Color(0xFFF2F2F5), fontSize = 14.sp, lineHeight = 20.sp,
            maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.fillMaxWidth().height(30.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(video.author, color = PhoneMuted, fontSize = 11.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconButton(onClick = { c.onWatchLater(video) }, modifier = Modifier.size(30.dp)) {
                BiliIcon(BiliGlyph.WATCH_LATER, Modifier.size(16.dp), PhoneMuted, "加入稍后再看")
            }
        }
    }
}

@Composable
private fun PhoneProfile(state: VrBiliUiState, c: VrBiliCallbacks) {
    Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(62.dp).background(Brush.linearGradient(listOf(Color(0xFF62465D), Color(0xFF252936))), CircleShape),
                contentAlignment = Alignment.Center) { BiliIcon(BiliGlyph.PROFILE, Modifier.size(29.dp), Color(0xFFFFBED4)) }
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(state.profileName ?: "登录哔哩哔哩", color = Color.White, fontSize = 21.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (state.profileName == null) "管理账号与观看内容" else "哔哩哔哩账号",
                    color = PhoneMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
            }
            TextButton(onClick = c.onLogin) { Text(if (state.profileName == null) "登录" else "账号", color = PhonePink) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            VrBiliProfileSection.entries.forEach { section ->
                val selected = state.profileSection == section
                val label = when (section) {
                    VrBiliProfileSection.HISTORY -> "历史"
                    VrBiliProfileSection.FAVORITES -> "收藏"
                    VrBiliProfileSection.WATCH_LATER -> "稍后再看"
                }
                val load = when (section) {
                    VrBiliProfileSection.HISTORY -> state.history
                    VrBiliProfileSection.FAVORITES -> state.favorites
                    VrBiliProfileSection.WATCH_LATER -> state.watchLater
                }
                val count = (load as? VrBiliLoadState.Ready)?.value?.size
                Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                    .background(if (selected) Color(0xFF35232F) else PhonePanel)
                    .clickable { c.onOpenProfileSection(section) }.padding(14.dp)) {
                    Text(count?.toString() ?: "—", color = if (selected) PhonePink else Color.White,
                        fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
                    Text(label, color = if (selected) Color(0xFFF9C1D3) else PhoneMuted,
                        fontSize = 12.sp, modifier = Modifier.padding(top = 7.dp), maxLines = 1)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("以上列表仅保存在本机", color = PhoneMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = c.onPickVideo) { Text("打开本地视频", color = PhonePink, fontSize = 12.sp) }
        }
    }
}

@Composable
private fun PhoneDynamic(c: VrBiliCallbacks) {
    Column(Modifier.fillMaxWidth().padding(vertical = 42.dp, horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(76.dp).background(PhonePanel, CircleShape), contentAlignment = Alignment.Center) {
            BiliIcon(BiliGlyph.DYNAMIC, Modifier.size(32.dp), PhonePink)
        }
        Text("关注的动态", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 24.sp,
            modifier = Modifier.padding(top = 23.dp))
        Text("在哔哩哔哩官方动态页查看关注更新", color = PhoneMuted, fontSize = 13.sp,
            modifier = Modifier.padding(top = 10.dp, bottom = 22.dp))
        Surface(onClick = { c.onRetry(VrBiliPage.DYNAMIC) }, color = PhonePink, shape = RoundedCornerShape(14.dp)) {
            Text("打开官方动态", color = PhoneBackground, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 25.dp, vertical = 15.dp))
        }
    }
}

@Composable
private fun PhoneEmpty(title: String, detail: String, action: String? = null, click: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 34.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium)
        Text(detail, color = PhoneMuted, fontSize = 13.sp, lineHeight = 21.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null) TextButton(onClick = click) { Text(action, color = PhonePink) }
    }
}

@Composable
private fun PhoneDock(state: VrBiliUiState, c: VrBiliCallbacks, modifier: Modifier) {
    Box(modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(
        PhoneBackground.copy(alpha = 0f), PhoneBackground.copy(alpha = .97f),
    ))).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp),
        contentAlignment = Alignment.Center) {
        Surface(Modifier.widthIn(max = 480.dp).fillMaxWidth().height(64.dp),
            color = Color(0xFF20242E), shape = RoundedCornerShape(32.dp), shadowElevation = 12.dp) {
            Row(Modifier.fillMaxSize().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                val tabs = listOf("推荐" to BiliGlyph.HOME, "分区" to BiliGlyph.CATEGORY,
                    "刷视频" to BiliGlyph.PLAY, "动态" to BiliGlyph.DYNAMIC, "我的" to BiliGlyph.PROFILE)
                tabs.forEachIndexed { index, (title, glyph) ->
                    val page = when (index) {
                        0 -> VrBiliPage.HOME
                        1 -> VrBiliPage.CATEGORIES
                        3 -> VrBiliPage.DYNAMIC
                        else -> VrBiliPage.PROFILE
                    }
                    val selected = index != 2 && state.page == page && state.searchQuery.isBlank()
                    Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(28.dp))
                        .background(if (selected) PhonePink.copy(alpha = .12f) else Color.Transparent)
                        .clickable { if (index == 2) c.onFeedModeChanged(true) else c.onNavigate(page) },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        BiliIcon(glyph, Modifier.size(21.dp), if (selected || index == 2) PhonePink else PhoneMuted, title)
                        Text(title, color = if (selected) PhonePink else PhoneMuted, fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
}
