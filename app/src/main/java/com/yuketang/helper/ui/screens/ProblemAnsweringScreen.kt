package com.yuketang.helper.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yuketang.helper.data.ProblemItem
import com.yuketang.helper.data.ProblemOption
import com.yuketang.helper.data.ProblemType
import com.yuketang.helper.service.ClassroomLiveState
import com.yuketang.helper.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProblemAnsweringScreen(
    state: ClassroomLiveState,
    aiEnabled: Boolean,
    allowTimeoutRetry: Boolean,
    onBackToSlides: (() -> Unit)?,
    onRefreshPresentation: () -> Unit,
    onProblemSelect: (String) -> Unit,
    onSolveWithAi: (String) -> Unit,
    onSubmitProblem: (ProblemItem, List<String>, Boolean) -> Unit,
    getDraft: (String) -> String,
    saveDraft: (String, String) -> Unit,
    getBlankDraft: (String, Int) -> String,
    saveBlankDraft: (String, Int, String) -> Unit
) {
    var showSlidePreview by remember { mutableStateOf(true) }
    var fullImageUrl by remember { mutableStateOf<String?>(null) }

    if (fullImageUrl != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable { fullImageUrl = null },
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = fullImageUrl,
                contentDescription = "课件原图",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )
            IconButton(
                onClick = { fullImageUrl = null },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
            ) {
                Icon(Icons.Default.Close, contentDescription = "关闭", tint = Color.White)
            }
        }
        return
    }

    val submittedCount = state.problems.count { it.isSubmitted }
    val unlockedCount = state.problems.count { it.isUnlocked }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = if (state.inLesson) "随堂答题 · ${state.courseName}" else "随堂答题",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (state.inLesson) {
                                "已发布 $unlockedCount 题 · 已提交 $submittedCount / ${state.problems.size}"
                            } else {
                                "进入课堂后，老师发布的题目将显示在这里"
                            },
                            fontSize = 11.sp,
                            color = YktTextSecondary
                        )
                    }
                },
                navigationIcon = {
                    if (onBackToSlides != null) {
                        IconButton(onClick = onBackToSlides) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回课件")
                        }
                    }
                },
                actions = {
                    if (state.inLesson) {
                        IconButton(onClick = onRefreshPresentation) {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新题目与课件")
                        }
                    }
                    if (onBackToSlides != null && state.inLesson) {
                        TextButton(onClick = onBackToSlides) {
                            Text("看课件")
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (!state.inLesson) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .background(YktBg),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        Icons.Default.Assignment,
                        contentDescription = null,
                        tint = YktTextSecondary.copy(alpha = 0.45f),
                        modifier = Modifier.size(56.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("尚未进入课堂", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = YktTextPrimary)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "在「课堂」页直接免扫码进班后，老师发布的题目和待发随堂题都会在此独立页面展示，支持手动答题与超时补交。",
                        fontSize = 13.sp,
                        color = YktTextSecondary
                    )
                }
            }
            return@Scaffold
        }

        if (state.problems.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .background(YktBg),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Icon(
                        Icons.Default.Quiz,
                        contentDescription = null,
                        tint = YktTextSecondary.copy(alpha = 0.45f),
                        modifier = Modifier.size(52.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("当前课堂暂无随堂习题", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = YktTextPrimary)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("老师发布题目后会立即在此显示并提醒", fontSize = 12.sp, color = YktTextSecondary)
                }
            }
            return@Scaffold
        }

        val currentProblem = state.problems.firstOrNull { it.problemId == state.selectedProblemId }
            ?: state.problems.lastOrNull { it.isUnlocked }
            ?: state.problems.last()

        var selectedOptions by remember(currentProblem.problemId, currentProblem.aiAnswer, currentProblem.answers) {
            mutableStateOf(
                when {
                    currentProblem.answers.isNotEmpty() -> currentProblem.answers
                    currentProblem.aiAnswer.isNotEmpty() -> currentProblem.aiAnswer
                    else -> emptyList()
                }
            )
        }

        var blankInputs by remember(currentProblem.problemId, currentProblem.aiAnswer, currentProblem.answers) {
            val count = currentProblem.blanks.size.coerceAtLeast(1)
            val init = List(count) { idx ->
                currentProblem.answers.getOrNull(idx)
                    ?: currentProblem.aiAnswer.getOrNull(idx)
                    ?: getBlankDraft(currentProblem.problemId, idx)
            }
            mutableStateOf(init)
        }

        var shortAnswerText by remember(currentProblem.problemId, currentProblem.aiAnswer, currentProblem.answers) {
            val initial = currentProblem.answers.firstOrNull()
                ?: currentProblem.aiAnswer.firstOrNull()
                ?: getDraft(currentProblem.problemId)
            mutableStateOf(initial)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(YktBg)
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 题目切换栏
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(state.problems) { idx, p ->
                    val isSelected = p.problemId == currentProblem.problemId
                    val statusTag = when {
                        p.isSubmitted -> " ✓"
                        p.isTimedOut -> " · 可补交"
                        p.isUnlocked && p.remainingSec > 0 -> " · ${p.remainingSec}s"
                        p.isUnlocked -> " · 已发"
                        else -> " · 预览"
                    }
                    FilterChip(
                        selected = isSelected,
                        onClick = { onProblemSelect(p.problemId) },
                        label = {
                            Text(
                                text = "第${idx + 1}题$statusTag",
                                fontSize = 12.sp
                            )
                        }
                    )
                }
            }

            // 倒计时 / 超时补交状态条（绝不锁死输入框）
            if (currentProblem.isUnlocked && currentProblem.limitSec > 0) {
                val isTimedOut = currentProblem.isTimedOut
                Surface(
                    color = if (isTimedOut) YktPurple.copy(alpha = 0.12f) else YktOrange.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isTimedOut) Icons.Default.History else Icons.Default.Timer,
                            contentDescription = null,
                            tint = if (isTimedOut) YktPurple else YktOrange,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isTimedOut) {
                                if (allowTimeoutRetry) "倒计时已结束 · 仍支持手动提交或超时补交 (Retry)"
                                else "倒计时已结束 · 可点击下方「超时补交 (Retry)」尝试提交"
                            } else {
                                "作答倒计时：${currentProblem.remainingSec} 秒"
                            },
                            color = if (isTimedOut) YktPurple else YktOrange,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            } else if (!currentProblem.isUnlocked) {
                Surface(
                    color = YktBlueLight,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Visibility, contentDescription = null, tint = YktBlueDark, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "该题尚未正式发布（提前预览），可先准备答案，老师发题后直接提交。",
                            color = YktBlueDark,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            // 题目主卡片
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(color = YktBlueLight, shape = RoundedCornerShape(6.dp)) {
                                Text(
                                    text = ProblemType.fromId(currentProblem.problemType).label,
                                    color = YktBlueDark,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            if (currentProblem.score > 0) {
                                Text("${currentProblem.score} 分", fontSize = 12.sp, color = YktTextSecondary)
                            }
                        }

                        if (currentProblem.isSubmitted) {
                            Text(
                                text = (if (currentProblem.isLateSubmitted) "已补交: " else "已提交: ") +
                                    currentProblem.submittedSummary.ifBlank { currentProblem.answers.joinToString(",") },
                                color = if (currentProblem.isLateSubmitted) YktPurple else YktGreen,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Text(
                        text = currentProblem.body.ifBlank { "（题干位于对应课件页图片中，可查看下方课件原图）" },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = YktTextPrimary
                    )

                    // 对应课件页缩略图（可折叠与点击放大）
                    if (currentProblem.slideImageUrl.isNotBlank()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showSlidePreview = !showSlidePreview },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "对应课件第 ${currentProblem.slideIndex} 页（点击图片可放大）",
                                    fontSize = 12.sp,
                                    color = YktBlueDark,
                                    fontWeight = FontWeight.Medium
                                )
                                Icon(
                                    imageVector = if (showSlidePreview) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                    tint = YktBlueDark
                                )
                            }
                            if (showSlidePreview) {
                                AsyncImage(
                                    model = currentProblem.slideImageUrl,
                                    contentDescription = "题目对应课件",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(175.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFF1A1C1E))
                                        .clickable { fullImageUrl = currentProblem.slideImageUrl },
                                    contentScale = ContentScale.Fit
                                )
                            }
                        }
                    }

                    // 作答交互区（全程开放，不锁死）
                    when (currentProblem.problemType) {
                        ProblemType.SINGLE.id,
                        ProblemType.POLLING.id,
                        ProblemType.JUDGEMENT.id,
                        ProblemType.MULTIPLE.id -> {
                            val isMultiple = currentProblem.problemType == ProblemType.MULTIPLE.id
                            val displayOptions = if (currentProblem.options.isNotEmpty()) {
                                currentProblem.options
                            } else if (currentProblem.problemType == ProblemType.JUDGEMENT.id) {
                                listOf(
                                    ProblemOption("true", "正确"),
                                    ProblemOption("false", "错误")
                                )
                            } else emptyList()

                            displayOptions.forEach { opt ->
                                val checked = selectedOptions.contains(opt.key)
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (checked) YktBlueLight else YktBg,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedOptions = if (isMultiple) {
                                                if (checked) selectedOptions - opt.key else selectedOptions + opt.key
                                            } else {
                                                listOf(opt.key)
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${opt.key}.",
                                            fontWeight = FontWeight.Bold,
                                            color = if (checked) YktBlueDark else YktTextPrimary
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = opt.value,
                                            color = if (checked) YktBlueDark else YktTextPrimary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (checked) {
                                            Icon(
                                                Icons.Default.CheckCircle,
                                                contentDescription = null,
                                                tint = YktBlue,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        ProblemType.FILL_BLANK.id -> {
                            blankInputs.forEachIndexed { idx, valText ->
                                OutlinedTextField(
                                    value = valText,
                                    onValueChange = { newVal ->
                                        val mutable = blankInputs.toMutableList()
                                        mutable[idx] = newVal
                                        blankInputs = mutable
                                        saveBlankDraft(currentProblem.problemId, idx, newVal)
                                    },
                                    label = { Text("第 ${idx + 1} 空（自动保存草稿）") },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true
                                )
                            }
                        }

                        ProblemType.SHORT_ANSWER.id -> {
                            OutlinedTextField(
                                value = shortAnswerText,
                                onValueChange = {
                                    shortAnswerText = it
                                    saveDraft(currentProblem.problemId, it)
                                },
                                label = { Text("主观题作答（实时保存草稿，支持超时补交）") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 120.dp),
                                maxLines = 8
                            )
                        }
                    }

                    val currentAnswerPayload = when (currentProblem.problemType) {
                        ProblemType.FILL_BLANK.id -> blankInputs
                        ProblemType.SHORT_ANSWER.id -> listOf(shortAnswerText)
                        else -> selectedOptions
                    }

                    // 操作按钮区：手动提交为主，AI 解析完全可选
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (aiEnabled) {
                            OutlinedButton(
                                onClick = { onSolveWithAi(currentProblem.problemId) },
                                enabled = !currentProblem.isAiSolving,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                if (currentProblem.isAiSolving) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("解析中...")
                                } else {
                                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("AI 解析")
                                }
                            }
                        }

                        Button(
                            onClick = {
                                onSubmitProblem(currentProblem, currentAnswerPayload, false)
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                when {
                                    currentProblem.isTimedOut -> "提交 / 超时补交"
                                    currentProblem.isSubmitted -> "重新提交 (覆盖)"
                                    else -> "提交答案"
                                }
                            )
                        }
                    }

                    // 显式超时补交按钮
                    OutlinedButton(
                        onClick = { onSubmitProblem(currentProblem, currentAnswerPayload, true) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.History, contentDescription = null, tint = YktPurple, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("强制超时补交 (Retry 接口)", fontSize = 13.sp, color = YktPurple)
                    }

                    if (currentProblem.aiError != null) {
                        Text(currentProblem.aiError, color = YktRed, fontSize = 12.sp)
                    }

                    if (currentProblem.aiAnswer.isNotEmpty() || currentProblem.aiExplanation.isNotBlank()) {
                        Surface(
                            color = YktPurple.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "AI 建议答案：${currentProblem.aiAnswer.joinToString(", ")}",
                                    color = YktPurple,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                if (currentProblem.aiExplanation.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = currentProblem.aiExplanation,
                                        color = YktTextPrimary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
