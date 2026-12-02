package com.yuketang.helper.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yuketang.helper.data.ProblemType
import com.yuketang.helper.service.ClassroomLiveState
import com.yuketang.helper.ui.theme.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ClassroomScreen(
    state: ClassroomLiveState,
    onMinimize: () -> Unit,
    onExitLesson: () -> Unit,
    onRefreshPresentation: () -> Unit,
    onFollowTeacherChange: (Boolean) -> Unit,
    onSlideSelect: (Int) -> Unit,
    onOpenAnsweringPage: (String?) -> Unit,
    onDismissNewProblemBanner: () -> Unit
) {
    var isFullScreen by remember { mutableStateOf(false) }
    var showThumbnails by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) }
    val slides = state.presentation?.slides.orEmpty()
    val scope = rememberCoroutineScope()

    val pagerState = rememberPagerState(
        initialPage = state.currentSlideIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0)),
        pageCount = { slides.size.coerceAtLeast(1) }
    )

    LaunchedEffect(state.currentSlideIndex, slides.size) {
        if (slides.isNotEmpty()) {
            val target = state.currentSlideIndex.coerceIn(0, slides.lastIndex)
            if (pagerState.currentPage != target) {
                pagerState.animateScrollToPage(target)
            }
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        if (slides.isNotEmpty() && pagerState.currentPage != state.currentSlideIndex) {
            onSlideSelect(pagerState.currentPage)
        }
    }

    if (isFullScreen) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        LaunchedEffect(pagerState.currentPage) {
            scale = 1f
            offset = Offset.Zero
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (slides.isNotEmpty()) {
                HorizontalPager(
                    state = pagerState,
                    beyondBoundsPageCount = 1,
                    userScrollEnabled = scale <= 1.02f,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    val slide = slides[page]
                    AsyncImage(
                        model = slide.cover.ifBlank { slide.thumbnail },
                        contentDescription = "Slide ${slide.index}",
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(page) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        if (scale > 1.1f) {
                                            scale = 1f
                                            offset = Offset.Zero
                                        } else {
                                            scale = 2f
                                        }
                                    }
                                )
                            }
                            .pointerInput(page) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val newScale = (scale * zoom).coerceIn(1f, 4f)
                                    scale = newScale
                                    offset = if (newScale > 1f) offset + pan else Offset.Zero
                                }
                            }
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y
                            ),
                        contentScale = ContentScale.Fit
                    )
                }
            }
            IconButton(
                onClick = { isFullScreen = false },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
            ) {
                Icon(Icons.Default.FullscreenExit, contentDescription = "退出全屏", tint = Color.White)
            }
            Text(
                text = if (slides.isNotEmpty()) "${pagerState.currentPage + 1} / ${slides.size}" else "0 / 0",
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = state.courseName.ifBlank { "雨课堂直播" },
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (state.isConnected) "实时连接正常" else (state.connectionError ?: "连接中..."),
                            fontSize = 11.sp,
                            color = if (state.isConnected) YktGreen else YktOrange
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onMinimize) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回主页（保持听课）")
                    }
                },
                actions = {
                    IconButton(onClick = onRefreshPresentation) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新课件与题目")
                    }
                    if (state.problems.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = { onOpenAnsweringPage(null) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.padding(end = 4.dp)
                        ) {
                            Icon(Icons.Default.EditNote, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("答题 (${state.problems.size})", fontSize = 12.sp)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("同步", fontSize = 11.sp, color = YktTextSecondary)
                        Switch(
                            checked = state.followTeacherSlide,
                            onCheckedChange = onFollowTeacherChange,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                    }
                    TextButton(
                        onClick = onExitLesson,
                        contentPadding = PaddingValues(horizontal = 6.dp)
                    ) {
                        Text("退出", fontSize = 12.sp, color = YktRed)
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(YktBg)
        ) {
            // Top Split: Paginated PPT Viewer
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(225.dp)
                    .background(Color(0xFF1A1C1E))
            ) {
                if (slides.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = state.statusBanner ?: "等待老师放映课件...",
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 13.sp
                        )
                    }
                } else {
                    HorizontalPager(
                        state = pagerState,
                        beyondBoundsPageCount = 1,
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        val slide = slides[page]
                        AsyncImage(
                            model = slide.cover.ifBlank { slide.thumbnail },
                            contentDescription = "第 ${slide.index} 页",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit
                        )
                    }

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "${pagerState.currentPage + 1}/${slides.size}",
                            color = Color.White,
                            fontSize = 12.sp
                        )
                        Icon(
                            Icons.Default.Collections,
                            contentDescription = "缩略图",
                            tint = Color.White,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { showThumbnails = !showThumbnails }
                        )
                        Icon(
                            Icons.Default.Fullscreen,
                            contentDescription = "全屏",
                            tint = Color.White,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { isFullScreen = true }
                        )
                    }
                }
            }

            if (showThumbnails && slides.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF26282B))
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(slides) { index, slide ->
                        val selected = index == pagerState.currentPage
                        Box(
                            modifier = Modifier
                                .size(78.dp, 54.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .border(
                                    width = if (selected) 2.dp else 0.dp,
                                    color = if (selected) YktBlue else Color.Transparent,
                                    shape = RoundedCornerShape(6.dp)
                                )
                                .clickable {
                                    scope.launch { pagerState.animateScrollToPage(index) }
                                }
                        ) {
                            AsyncImage(
                                model = slide.thumbnail.ifBlank { slide.cover },
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                    }
                }
            }

            // Bottom Split: Tabs (Quizzes & Timeline)
            TabRow(selectedTabIndex = selectedTab, containerColor = Color.White) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("随堂习题 (${state.problems.size})") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("课堂时间线 (${state.timeline.size})") }
                )
            }

            if (selectedTab == 0) {
                ProblemDirectoryPanel(
                    state = state,
                    onOpenProblem = { pid -> onOpenAnsweringPage(pid) }
                )
            } else {
                TimelinePanel(
                    state = state,
                    onJumpToProblem = { pid -> onOpenAnsweringPage(pid) }
                )
            }

            if (state.latestUnlockedProblemId != null) {
                Surface(
                    color = YktBlueDark,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Quiz, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "老师发布了新随堂习题，点击前往独立答题页",
                            color = Color.White,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                val pid = state.latestUnlockedProblemId
                                onDismissNewProblemBanner()
                                onOpenAnsweringPage(pid)
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = Color.Yellow)
                        ) {
                            Text("去答题", fontWeight = FontWeight.Bold)
                        }
                        IconButton(
                            onClick = onDismissNewProblemBanner,
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "关闭", tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProblemDirectoryPanel(
    state: ClassroomLiveState,
    onOpenProblem: (String) -> Unit
) {
    if (state.problems.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("当前课件暂无随堂习题", color = YktTextSecondary, fontSize = 14.sp)
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        itemsIndexed(state.problems, key = { _, p -> p.problemId }) { idx, p ->
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenProblem(p.problemId) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("第 ${idx + 1} 题", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = YktTextPrimary)
                            Surface(color = YktBlueLight, shape = RoundedCornerShape(6.dp)) {
                                Text(
                                    text = ProblemType.fromId(p.problemType).label,
                                    color = YktBlueDark,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            val statusText = when {
                                p.isSubmitted -> if (p.isLateSubmitted) "已补交 ✓" else "已提交 ✓"
                                p.isTimedOut -> "可补交"
                                p.isUnlocked && p.remainingSec > 0 -> "倒计时 ${p.remainingSec}s"
                                p.isUnlocked -> "已发布"
                                else -> "提前预览"
                            }
                            val statusColor = when {
                                p.isSubmitted -> YktGreen
                                p.isTimedOut -> YktPurple
                                p.isUnlocked -> YktOrange
                                else -> YktTextSecondary
                            }
                            Text(statusText, fontSize = 11.sp, color = statusColor, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            text = p.body.ifBlank { "（题干在课件第 ${p.slideIndex} 页图片中，点击进入独立答题页查看）" },
                            fontSize = 13.sp,
                            color = YktTextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = { onOpenProblem(p.problemId) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(if (p.isSubmitted) "查看" else "作答", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelinePanel(
    state: ClassroomLiveState,
    onJumpToProblem: (String) -> Unit
) {
    val sdf = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    if (state.timeline.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("暂无课堂动态", color = YktTextSecondary, fontSize = 14.sp)
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(state.timeline.reversed(), key = { it.id }) { ev ->
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !ev.problemId.isNullOrBlank()) {
                        ev.problemId?.let(onJumpToProblem)
                    }
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = when (ev.type) {
                            "problem" -> Icons.Default.Quiz
                            "randompick" -> Icons.Default.PersonSearch
                            "notification" -> Icons.Default.LocationOn
                            else -> Icons.Default.Info
                        },
                        contentDescription = null,
                        tint = when (ev.type) {
                            "problem" -> YktPurple
                            "randompick" -> YktOrange
                            "notification" -> YktGreen
                            else -> YktBlue
                        }
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(ev.title, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        if (!ev.subtitle.isNullOrBlank()) {
                            Text(ev.subtitle, fontSize = 12.sp, color = YktGreen)
                        }
                    }
                    Text(
                        text = sdf.format(Date(ev.timestamp)),
                        fontSize = 11.sp,
                        color = YktTextSecondary
                    )
                }
            }
        }
    }
}
