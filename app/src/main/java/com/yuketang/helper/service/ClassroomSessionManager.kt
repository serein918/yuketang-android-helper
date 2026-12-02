package com.yuketang.helper.service

import com.yuketang.helper.data.*
import com.yuketang.helper.network.AiApiClient
import com.yuketang.helper.network.ClassroomWebSocket
import com.yuketang.helper.network.YuketangApi
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ClassroomLiveState(
    val inLesson: Boolean = false,
    val lessonId: String = "",
    val courseName: String = "",
    val isConnected: Boolean = false,
    val connectionError: String? = null,
    val presentation: PresentationData? = null,
    val currentSlideIndex: Int = 0,
    val followTeacherSlide: Boolean = true,
    val problems: List<ProblemItem> = emptyList(),
    val selectedProblemId: String? = null,
    val latestUnlockedProblemId: String? = null,
    val countdownSec: Int = 0,
    val timeline: List<TimelineEvent> = emptyList(),
    val statusBanner: String? = null
)

class ClassroomSessionManager(
    private val storage: AppStorage,
    private val api: YuketangApi,
    private val aiClient: AiApiClient,
    private val notifier: NotificationHelper
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(ClassroomLiveState())
    val state: StateFlow<ClassroomLiveState> = _state.asStateFlow()

    private val _liveLessons = MutableStateFlow<List<OnLessonItem>>(emptyList())
    val liveLessons: StateFlow<List<OnLessonItem>> = _liveLessons.asStateFlow()

    private var detectedLessons: List<OnLessonItem> = emptyList()
    private val knownActiveLessons = linkedMapOf<String, Pair<OnLessonItem, Long>>()

    private var webSocket: ClassroomWebSocket? = null
    private var tickerJob: Job? = null
    private var currentUid: String? = null
    private var lastPresentationId: String? = null
    private val loadedPresentations = mutableMapOf<String, PresentationData>()
    private val pendingTimelineUnlocks = mutableMapOf<String, Triple<Long, Int, Long>>()

    fun updateDetectedLessons(lessons: List<OnLessonItem>) {
        detectedLessons = lessons
        publishMergedLessons()
    }

    fun rememberActiveLesson(item: OnLessonItem) {
        if (item.lessonId.isBlank()) return
        val existing = knownActiveLessons[item.lessonId]?.first
        val mergedName = if (item.courseName.isNotBlank() && item.courseName != "雨课堂直播") {
            item.courseName
        } else {
            existing?.courseName?.takeIf { it.isNotBlank() } ?: item.courseName.ifBlank { "雨课堂直播" }
        }
        knownActiveLessons[item.lessonId] = item.copy(courseName = mergedName) to System.currentTimeMillis()
        publishMergedLessons()
    }

    fun removeActiveLesson(lessonId: String) {
        if (knownActiveLessons.remove(lessonId) != null) {
            publishMergedLessons()
        }
    }

    private fun publishMergedLessons() {
        val now = System.currentTimeMillis()
        val maxAgeMs = 150L * 60L * 1000L // 2.5 小时未收到下课事件时自动过期
        knownActiveLessons.entries.removeAll { now - it.value.second > maxAgeMs }

        val merged = linkedMapOf<String, OnLessonItem>()
        for (item in detectedLessons) {
            merged[item.lessonId] = item
        }
        for ((lid, pair) in knownActiveLessons) {
            if (!merged.containsKey(lid)) {
                merged[lid] = pair.first
            }
        }
        _liveLessons.value = merged.values.toList()
    }

    fun enterLesson(uid: String, lessonId: String, courseName: String) {
        val tokens = api.getLessonTokens(uid) ?: return
        leaveLesson()
        currentUid = uid
        _state.value = ClassroomLiveState(
            inLesson = true,
            lessonId = lessonId,
            courseName = courseName,
            statusBanner = "正在连接课堂实时通道..."
        )
        val ws = ClassroomWebSocket(
            client = api.client,
            server = storage.selectedServer,
            uid = uid,
            lessonId = lessonId,
            lessonToken = tokens.lessonToken,
            onMessage = { msg -> scope.launch { handleWsMessage(msg) } },
            onStatusChange = { connected, err ->
                _state.update {
                    it.copy(
                        isConnected = connected,
                        connectionError = err,
                        statusBanner = if (connected) "已连接课堂" else err
                    )
                }
                if (connected) {
                    notifier.updateKeepAliveNotification("正在听课：$courseName", "实时监听随堂习题与签到")
                }
            }
        )
        webSocket = ws
        ws.connect()
        startProblemTicker()
    }

    fun leaveLesson() {
        tickerJob?.cancel()
        tickerJob = null
        webSocket?.close()
        webSocket = null
        currentUid = null
        loadedPresentations.clear()
        pendingTimelineUnlocks.clear()
        lastPresentationId = null
        _state.value = ClassroomLiveState()
    }

    fun refreshCurrentPresentation() {
        val presId = _state.value.presentation?.id
            ?: lastPresentationId
            ?: loadedPresentations.keys.lastOrNull()
            ?: return
        scope.launch {
            _state.update { it.copy(statusBanner = "正在刷新课件与题目...") }
            loadPresentation(presId, forceRefresh = true)
        }
    }

    fun dismissNewProblemBanner() {
        _state.update { it.copy(latestUnlockedProblemId = null) }
    }

    fun setFollowTeacher(follow: Boolean) {
        _state.update { it.copy(followTeacherSlide = follow) }
    }

    fun selectSlide(index: Int) {
        _state.update { it.copy(currentSlideIndex = index.coerceAtLeast(0)) }
    }

    fun selectProblem(problemId: String) {
        _state.update { it.copy(selectedProblemId = problemId) }
    }

    private suspend fun handleWsMessage(data: JSONObject) {
        val op = data.optString("op")
        when (op) {
            "hello", "fetchtimeline" -> {
                if (op == "hello" && data.optString("message") == "lesson finished") {
                    removeActiveLesson(_state.value.lessonId)
                    _state.update { it.copy(statusBanner = "课堂已结束") }
                    return
                }
                val timelineArr = data.optJSONArray("timeline")
                val presIds = linkedSetOf<String>()
                data.optString("presentation").takeIf { it.isNotBlank() && it != "null" }?.let { presIds.add(it) }
                data.optString("pres").takeIf { it.isNotBlank() && it != "null" }?.let { presIds.add(it) }
                var slideIndex = data.optInt("slideindex", 0)

                if (timelineArr != null) {
                    for (i in 0 until timelineArr.length()) {
                        val ev = timelineArr.optJSONObject(i) ?: continue
                        val pId = ev.optString("pres").takeIf { it.isNotBlank() && it != "null" }
                        if (pId != null) presIds.add(pId)
                        if (ev.optString("type") == "slide" && ev.has("si")) {
                            slideIndex = ev.optInt("si", slideIndex)
                        }
                    }
                    appendTimeline(timelineArr)
                }

                // 兼容 hello 中附带的已解锁题目列表
                val unlockedArr = data.optJSONArray("unlockedproblem")
                if (unlockedArr != null) {
                    val now = System.currentTimeMillis()
                    for (i in 0 until unlockedArr.length()) {
                        val pid = unlockedArr.opt(i)?.toString()?.trim() ?: ""
                        if (pid.isNotBlank() && pid != "null" && !pendingTimelineUnlocks.containsKey(pid)) {
                            pendingTimelineUnlocks[pid] = Triple(now, 0, now)
                        }
                    }
                }

                for (pId in presIds) {
                    loadPresentation(pId)
                }
                if (slideIndex > 0) {
                    jumpToSlide(slideIndex)
                }
            }

            "showpresentation" -> {
                val presId = data.optString("presentation").ifBlank { data.optString("pres") }
                val slideIndex = data.optInt("slideindex", 0)
                data.optJSONArray("timeline")?.let { appendTimeline(it) }
                if (presId.isNotBlank() && presId != "null") {
                    loadPresentation(presId, forceRefresh = true)
                }
                if (slideIndex > 0 && _state.value.followTeacherSlide) {
                    jumpToSlide(slideIndex)
                }
            }

            "slide", "slidenav" -> {
                val slideObj = data.optJSONObject("slide")
                val presId = data.optString("pres").ifBlank { slideObj?.optString("pres") ?: "" }
                if (presId.isNotBlank() && presId != "null" && !loadedPresentations.containsKey(presId)) {
                    loadPresentation(presId)
                }
                val idx = if (op == "slide") {
                    data.optInt("slideindex", -1)
                } else {
                    slideObj?.optInt("si", -1) ?: -1
                }
                if (idx >= 0 && _state.value.followTeacherSlide) {
                    jumpToSlide(idx)
                }
            }

            "unlockproblem" -> {
                val probObj = data.optJSONObject("problem") ?: data
                val problemId = probObj.optString("prob")
                    .ifBlank { probObj.optString("sid") }
                    .ifBlank { probObj.optString("problemId") }
                    .ifBlank { probObj.optString("problem_id") }
                if (problemId.isBlank()) return
                val limit = probObj.optInt("limit", 0)
                val dt = probObj.optLong("dt", System.currentTimeMillis())
                val presId = probObj.optString("pres").ifBlank { data.optString("pres") }
                val slideIndex = probObj.optInt("si", 0)
                onProblemUnlocked(problemId, limit, dt, slideIndex)
                if (presId.isNotBlank() && presId != "null") {
                    val missingDetail = _state.value.problems.firstOrNull { it.problemId == problemId }?.options?.isEmpty() != false
                    if (!loadedPresentations.containsKey(presId) || missingDetail) {
                        loadPresentation(presId, forceRefresh = true)
                    }
                }
            }

            "extendtime" -> {
                val probObj = data.optJSONObject("problem")
                val extend = probObj?.optInt("extend", 0) ?: 0
                val targetProbId = probObj?.optString("prob")?.takeIf { it.isNotBlank() }
                    ?: _state.value.selectedProblemId
                if (extend > 0 && targetProbId != null) {
                    val now = System.currentTimeMillis()
                    _state.update { curr ->
                        val updated = curr.problems.map { p ->
                            if (p.problemId == targetProbId) {
                                val newLimit = p.limitSec + extend
                                val unlockMs = if (p.unlockTimeMs > 0L) p.unlockTimeMs else now
                                val elapsed = ((now - unlockMs) / 1000L).toInt().coerceAtLeast(0)
                                val remain = (newLimit - elapsed).coerceAtLeast(0)
                                p.copy(
                                    limitSec = newLimit,
                                    unlockTimeMs = unlockMs,
                                    remainingSec = remain,
                                    isTimedOut = newLimit > 0 && remain <= 0
                                )
                            } else p
                        }
                        val activeRemain = updated.firstOrNull { it.problemId == curr.selectedProblemId }?.remainingSec
                            ?: curr.countdownSec + extend
                        curr.copy(problems = updated, countdownSec = activeRemain)
                    }
                }
            }

            "callpaused" -> {
                val ev = data.optJSONObject("event") ?: return
                if (ev.optString("code") == "RANDOM_PICK") {
                    val dt = ev.optLong("dt", System.currentTimeMillis())
                    val pickedUid = data.opt("uid")?.toString() ?: ""
                    val pickedName = data.optString("name", "")
                    val myAccounts = storage.getAccounts()
                    val isMe = myAccounts.any { it.uid == pickedUid }
                    addSingleEvent(
                        TimelineEvent(
                            id = UUID.randomUUID().toString(),
                            type = "randompick",
                            code = "RANDOM_PICK",
                            title = ev.optString("title", "随机点名") + if (pickedName.isNotBlank()) "：$pickedName" else "",
                            timestamp = dt
                        )
                    )
                    if (isMe) {
                        notifier.notifyRandomPick("随机点名提醒", "老师点到了你：$pickedName")
                    }
                }
            }

            "showfinished", "lessonfinished" -> {
                if (op == "lessonfinished") {
                    removeActiveLesson(_state.value.lessonId)
                }
                val ev = data.optJSONObject("event") ?: return
                addSingleEvent(
                    TimelineEvent(
                        id = UUID.randomUUID().toString(),
                        type = "event",
                        code = ev.optString("code"),
                        title = ev.optString("title", if (op == "lessonfinished") "已下课" else "幻灯片结束放映"),
                        timestamp = ev.optLong("dt", System.currentTimeMillis())
                    )
                )
            }

            "notification" -> {
                val list = data.optJSONArray("notifications") ?: return
                for (i in 0 until list.length()) {
                    val n = list.getJSONObject(i)
                    handleClassroomNotification(n.optString("content"), n.optString("code"))
                }
            }
        }
    }

    private suspend fun loadPresentation(presentationId: String, forceRefresh: Boolean = false) {
        val uid = currentUid ?: return
        lastPresentationId = presentationId
        val cached = loadedPresentations[presentationId]
        val pres = if (!forceRefresh && cached != null) {
            cached
        } else {
            val res = api.fetchPresentation(uid, presentationId)
            if (res.data == null) {
                _state.update {
                    it.copy(statusBanner = res.error ?: "课件加载失败，可点击右上角刷新重试")
                }
                return
            }
            res.data
        }
        loadedPresentations[presentationId] = pres
        val extractedProblems = pres.slides.mapNotNull { it.problem }
        _state.update { curr ->
            val merged = mergeProblems(curr.problems, extractedProblems)
            val resolvedName = if (curr.courseName.isBlank() || curr.courseName == "雨课堂直播") {
                pres.title.ifBlank { curr.courseName }
            } else {
                curr.courseName
            }
            if (resolvedName.isNotBlank() && resolvedName != "雨课堂直播" && curr.lessonId.isNotBlank()) {
                rememberActiveLesson(
                    OnLessonItem(
                        courseId = "",
                        classroomId = "",
                        lessonId = curr.lessonId,
                        courseName = resolvedName,
                        title = pres.title
                    )
                )
            }
            curr.copy(
                courseName = resolvedName,
                presentation = pres,
                problems = merged,
                selectedProblemId = curr.selectedProblemId ?: merged.lastOrNull()?.problemId,
                statusBanner = if (curr.isConnected) "已连接课堂" else curr.statusBanner
            )
        }
    }

    private fun mergeProblems(existing: List<ProblemItem>, incoming: List<ProblemItem>): List<ProblemItem> {
        val map = existing.associateBy { it.problemId }.toMutableMap()
        val now = System.currentTimeMillis()
        for (p in incoming) {
            val old = map[p.problemId]
            val timelineInfo = pendingTimelineUnlocks[p.problemId]
            val mergedLimit = when {
                old != null && old.limitSec > 0 -> old.limitSec
                timelineInfo != null && timelineInfo.second > 0 -> timelineInfo.second
                else -> p.limitSec
            }
            val mergedDt = when {
                old != null && old.dt > 0L -> old.dt
                timelineInfo != null && timelineInfo.first > 0L -> timelineInfo.first
                else -> p.dt
            }
            val unlocked = (old?.isUnlocked == true) || timelineInfo != null
            val unlockMs = when {
                old != null && old.unlockTimeMs > 0L -> old.unlockTimeMs
                timelineInfo != null -> timelineInfo.third
                else -> 0L
            }
            val (remain, timedOut) = computeRemaining(mergedLimit, unlockMs, unlocked, now)

            if (old == null) {
                map[p.problemId] = p.copy(
                    limitSec = mergedLimit,
                    dt = mergedDt,
                    isUnlocked = unlocked,
                    unlockTimeMs = unlockMs,
                    remainingSec = remain,
                    isTimedOut = timedOut
                )
            } else {
                map[p.problemId] = p.copy(
                    problemType = if (p.body.isNotBlank() || p.options.isNotEmpty() || p.blanks.isNotEmpty()) p.problemType else old.problemType,
                    body = p.body.ifBlank { old.body },
                    options = p.options.ifEmpty { old.options },
                    blanks = p.blanks.ifEmpty { old.blanks },
                    slideIndex = if (p.slideIndex > 0) p.slideIndex else old.slideIndex,
                    slideTextContext = p.slideTextContext.ifBlank { old.slideTextContext },
                    slideImageUrl = p.slideImageUrl.ifBlank { old.slideImageUrl },
                    limitSec = mergedLimit,
                    dt = mergedDt,
                    isUnlocked = unlocked,
                    unlockTimeMs = unlockMs,
                    remainingSec = remain,
                    isTimedOut = timedOut,
                    isSubmitted = old.isSubmitted || p.isSubmitted,
                    isLateSubmitted = old.isLateSubmitted,
                    submittedSummary = old.submittedSummary.ifBlank { p.submittedSummary },
                    aiAnswer = old.aiAnswer.ifEmpty { p.aiAnswer },
                    aiExplanation = old.aiExplanation.ifBlank { p.aiExplanation }
                )
            }
        }
        return map.values.sortedBy { if (it.slideIndex > 0) it.slideIndex else Int.MAX_VALUE }
    }

    private fun computeRemaining(limitSec: Int, unlockTimeMs: Long, isUnlocked: Boolean, nowMs: Long): Pair<Int, Boolean> {
        if (!isUnlocked || limitSec <= 0 || unlockTimeMs <= 0L) return 0 to false
        val elapsedSec = ((nowMs - unlockTimeMs) / 1000L).toInt().coerceAtLeast(0)
        val remain = (limitSec - elapsedSec).coerceAtLeast(0)
        return remain to (remain <= 0)
    }

    private fun normalizeMillis(rawTs: Long): Long {
        if (rawTs <= 0L) return System.currentTimeMillis()
        return if (rawTs < 10_000_000_000L) rawTs * 1000L else rawTs
    }

    private fun jumpToSlide(slideIndexOneBasedOrZero: Int) {
        val slides = _state.value.presentation?.slides ?: return
        if (slides.isEmpty()) return
        val idx = slides.indexOfFirst { it.index == slideIndexOneBasedOrZero }
            .takeIf { it >= 0 }
            ?: (slideIndexOneBasedOrZero - 1).coerceIn(0, slides.lastIndex)
        _state.update { it.copy(currentSlideIndex = idx) }
    }

    private fun appendTimeline(arr: JSONArray) {
        val events = mutableListOf<TimelineEvent>()
        val unlockedIds = mutableListOf<Pair<String, Long>>()
        for (i in 0 until arr.length()) {
            val ev = arr.optJSONObject(i) ?: continue
            val type = ev.optString("type")
            if (type.isBlank() || type == "slide") continue
            val code = ev.optString("code")
            val dt = ev.optLong("dt", System.currentTimeMillis())
            val prob = ev.optString("prob")
            val limit = ev.optInt("limit", 0)
            events.add(
                TimelineEvent(
                    id = "${type}_${dt}_$i",
                    type = if (code == "RANDOM_PICK") "randompick" else type,
                    code = code,
                    title = when (type) {
                        "problem" -> if (limit > 0) "老师发布了随堂习题（限时 ${limit}秒）" else "老师发布了随堂习题"
                        else -> ev.optString("title", type)
                    },
                    timestamp = dt,
                    slideIndex = ev.optInt("si", -1).takeIf { it >= 0 },
                    problemId = prob.takeIf { it.isNotBlank() },
                    presentationId = ev.optString("pres").takeIf { it.isNotBlank() },
                    limitSec = limit.takeIf { it > 0 }
                )
            )
            if (type == "problem" && prob.isNotBlank()) {
                val unlockMs = normalizeMillis(dt)
                pendingTimelineUnlocks[prob] = Triple(dt, limit, unlockMs)
                unlockedIds.add(prob to dt)
            }
        }
        val now = System.currentTimeMillis()
        _state.update { curr ->
            val combined = (curr.timeline + events).distinctBy { it.id }
            val existingById = curr.problems.associateBy { it.problemId }.toMutableMap()

            // 先确保 timeline 中每一条已发布的题目在 problems 中都有记录（即使课件尚未拉取下来）
            for ((probId, rawDt) in unlockedIds) {
                val info = pendingTimelineUnlocks[probId] ?: continue
                val old = existingById[probId]
                if (old == null) {
                    val (remain, timedOut) = computeRemaining(info.second, info.third, true, now)
                    val slideIdxFromTimeline = events.firstOrNull { it.problemId == probId }?.slideIndex ?: 0
                    existingById[probId] = ProblemItem(
                        problemId = probId,
                        problemType = 1,
                        body = "随堂习题（ID: $probId，正在同步题干...）",
                        limitSec = info.second,
                        dt = rawDt,
                        slideIndex = slideIdxFromTimeline,
                        isUnlocked = true,
                        unlockTimeMs = info.third,
                        remainingSec = remain,
                        isTimedOut = timedOut
                    )
                } else {
                    val limitVal = if (old.limitSec > 0) old.limitSec else info.second
                    val unlockMs = if (old.unlockTimeMs > 0L) old.unlockTimeMs else info.third
                    val (remain, timedOut) = computeRemaining(limitVal, unlockMs, true, now)
                    existingById[probId] = old.copy(
                        isUnlocked = true,
                        dt = if (old.dt > 0L) old.dt else info.first,
                        limitSec = limitVal,
                        unlockTimeMs = unlockMs,
                        remainingSec = remain,
                        isTimedOut = timedOut
                    )
                }
            }

            val updatedList = existingById.values.sortedBy { if (it.slideIndex > 0) it.slideIndex else Int.MAX_VALUE }
            curr.copy(
                timeline = combined,
                problems = updatedList,
                selectedProblemId = curr.selectedProblemId ?: updatedList.lastOrNull()?.problemId
            )
        }
    }

    private fun addSingleEvent(event: TimelineEvent) {
        _state.update { curr ->
            curr.copy(timeline = curr.timeline + event)
        }
    }

    private fun onProblemUnlocked(problemId: String, limitSec: Int, dt: Long, slideIndex: Int = 0) {
        val now = System.currentTimeMillis()
        val unlockMs = now
        pendingTimelineUnlocks[problemId] = Triple(dt, limitSec, unlockMs)
        val currProblems = _state.value.problems.toMutableList()
        val idx = currProblems.indexOfFirst { it.problemId == problemId }
        val targetProblem = if (idx >= 0) {
            currProblems[idx].copy(
                limitSec = limitSec,
                dt = dt,
                slideIndex = if (currProblems[idx].slideIndex > 0) currProblems[idx].slideIndex else slideIndex,
                isUnlocked = true,
                unlockTimeMs = unlockMs,
                remainingSec = limitSec,
                isTimedOut = false
            ).also { currProblems[idx] = it }
        } else {
            ProblemItem(
                problemId = problemId,
                problemType = 1,
                body = "新随堂习题（ID: $problemId）",
                limitSec = limitSec,
                dt = dt,
                slideIndex = slideIndex,
                isUnlocked = true,
                unlockTimeMs = unlockMs,
                remainingSec = limitSec,
                isTimedOut = false
            ).also { currProblems.add(it) }
        }

        _state.update {
            it.copy(
                problems = currProblems,
                selectedProblemId = problemId,
                latestUnlockedProblemId = problemId,
                countdownSec = limitSec
            )
        }
        addSingleEvent(
            TimelineEvent(
                id = "prob_${problemId}_$dt",
                type = "problem",
                title = "新随堂习题：${targetProblem.body.take(30)}",
                subtitle = if (limitSec > 0) "作答倒计时 ${limitSec} 秒（超时仍可补交）" else null,
                timestamp = dt,
                problemId = problemId,
                limitSec = limitSec
            )
        )

        if (storage.notifyOnProblem) {
            val typeLabel = ProblemType.fromId(targetProblem.problemType).label
            val timeTip = if (limitSec > 0) "（限时 ${limitSec}s）" else ""
            notifier.notifyProblem(
                title = "新随堂$typeLabel$timeTip",
                body = targetProblem.body.ifBlank { "老师刚刚发布了一道随堂习题，点击进入答题页作答" },
                idOffset = problemId.hashCode()
            )
        }

        val aiConfig = storage.getAiApiConfig()
        if (aiConfig.enabled && aiConfig.autoAnswerEnabled && aiConfig.apiKey.isNotBlank() && !targetProblem.isSubmitted) {
            scope.launch {
                autoSolveAndSubmit(targetProblem, aiConfig)
            }
        }
    }

    private fun startProblemTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                delay(1000)
                val now = System.currentTimeMillis()
                _state.update { curr ->
                    var changed = false
                    val updated = curr.problems.map { p ->
                        if (p.isUnlocked && p.limitSec > 0 && p.unlockTimeMs > 0L) {
                            val (remain, timedOut) = computeRemaining(p.limitSec, p.unlockTimeMs, true, now)
                            if (remain != p.remainingSec || timedOut != p.isTimedOut) {
                                changed = true
                                p.copy(remainingSec = remain, isTimedOut = timedOut)
                            } else p
                        } else p
                    }
                    val selectedRemain = updated.firstOrNull { it.problemId == curr.selectedProblemId }?.remainingSec ?: 0
                    if (changed || selectedRemain != curr.countdownSec) {
                        curr.copy(problems = updated, countdownSec = selectedRemain)
                    } else curr
                }
            }
        }
    }

    suspend fun solveWithAi(problemId: String): Result<List<String>> {
        val problem = _state.value.problems.firstOrNull { it.problemId == problemId }
            ?: return Result.failure(IllegalArgumentException("未找到题目"))
        updateProblem(problemId) { it.copy(isAiSolving = true, aiError = null) }
        val result = aiClient.solveProblem(storage.getAiApiConfig(), problem)
        return result.fold(
            onSuccess = { res ->
                updateProblem(problemId) {
                    it.copy(
                        isAiSolving = false,
                        aiAnswer = res.answers,
                        aiExplanation = res.explanation,
                        aiError = null
                    )
                }
                Result.success(res.answers)
            },
            onFailure = { err ->
                updateProblem(problemId) {
                    it.copy(isAiSolving = false, aiError = err.message ?: "AI 接口调用失败")
                }
                Result.failure(err)
            }
        )
    }

    private suspend fun autoSolveAndSubmit(problem: ProblemItem, aiConfig: AiApiConfig) {
        val solveRes = solveWithAi(problem.problemId)
        val answers = solveRes.getOrNull() ?: return
        if (aiConfig.submitDelaySec > 0) {
            delay(aiConfig.submitDelaySec * 1000L)
        }
        val uid = currentUid ?: return
        val submitRes = submitProblemAnswer(
            uid = uid,
            problem = problem,
            answers = answers,
            allowTimeoutRetry = storage.allowTimeoutRetry
        )
        if (submitRes.isSuccess) {
            notifier.notifyProblem(
                title = "AI 已自动交卷",
                body = "答案：${answers.joinToString(", ")}",
                idOffset = problem.problemId.hashCode() + 1
            )
        }
    }

    suspend fun submitProblemAnswer(
        uid: String,
        problem: ProblemItem,
        answers: List<String>,
        allowTimeoutRetry: Boolean = storage.allowTimeoutRetry,
        forceRetry: Boolean = false
    ): Result<String> {
        val isShort = problem.problemType == ProblemType.SHORT_ANSWER.id
        val options = if (isShort) emptyList() else answers
        val content = if (isShort) answers.firstOrNull() ?: "" else ""
        val submitDt = problem.dt.takeIf { it > 0L } ?: problem.unlockTimeMs.takeIf { it > 0L }

        var usedRetry = forceRetry
        var resp = api.submitAnswer(
            uid = uid,
            problemId = problem.problemId,
            problemType = problem.problemType,
            options = options,
            content = content,
            retry = forceRetry,
            dt = submitDt
        )

        var code = resp?.optInt("code", -1) ?: -1
        if (code != 0 && !forceRetry && allowTimeoutRetry) {
            usedRetry = true
            resp = api.submitAnswer(
                uid = uid,
                problemId = problem.problemId,
                problemType = problem.problemType,
                options = options,
                content = content,
                retry = true,
                dt = submitDt
            )
            code = resp?.optInt("code", -1) ?: -1
        }

        return if (code == 0) {
            val summary = answers.joinToString(", ")
            updateProblem(problem.problemId) {
                it.copy(
                    isSubmitted = true,
                    isLateSubmitted = usedRetry,
                    submittedSummary = summary,
                    answers = answers
                )
            }
            Result.success(if (usedRetry) "超时补交成功：$summary" else "提交成功：$summary")
        } else {
            val msg = resp?.optString("msg", "提交失败 ($code)") ?: "网络请求失败"
            Result.failure(Exception(msg))
        }
    }

    private fun updateProblem(problemId: String, transform: (ProblemItem) -> ProblemItem) {
        _state.update { curr ->
            val updated = curr.problems.map { if (it.problemId == problemId) transform(it) else it }
            curr.copy(problems = updated)
        }
    }

    private suspend fun handleClassroomNotification(content: String, code: String) {
        val eventId = "notif_${System.currentTimeMillis()}_$code"
        addSingleEvent(
            TimelineEvent(
                id = eventId,
                type = "notification",
                code = code,
                title = content,
                timestamp = System.currentTimeMillis()
            )
        )
        if (code != "location_checkin_need_sign" || !storage.autoLocationCheckIn) return
        val uid = currentUid ?: return
        val lessonId = _state.value.lessonId
        val eligibility = api.getLocationCheckInEligibility(uid) ?: return
        if (!eligibility.optBoolean("needLocationSignIn", false)) return
        val session = eligibility.optJSONObject("session") ?: return
        val lat = session.optDouble("centerLat", 0.0)
        val lng = session.optDouble("centerLng", 0.0)
        val locName = session.optString("locationName", "教学楼")
        val submitRes = api.submitLocationCheckIn(uid, lessonId, lat, lng, locName)
        val ok = submitRes?.optInt("code", -1) == 0
        _state.update { curr ->
            curr.copy(
                timeline = curr.timeline.map {
                    if (it.id == eventId) it.copy(subtitle = if (ok) "已自动完成位置签到" else "位置签到失败")
                    else it
                }
            )
        }
        notifier.notifyCheckIn(
            title = if (ok) "位置签到成功" else "位置签到失败",
            body = if (ok) "已自动签到：$locName" else "请手动检查课堂签到状态"
        )
    }
}
