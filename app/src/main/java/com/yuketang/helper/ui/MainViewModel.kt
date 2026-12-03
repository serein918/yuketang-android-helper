package com.yuketang.helper.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yuketang.helper.YuketangApplication
import com.yuketang.helper.data.*
import com.yuketang.helper.network.AppQrInfo
import com.yuketang.helper.network.CheckInResult
import com.yuketang.helper.network.MpLoginEvent
import com.yuketang.helper.network.MpQrInfo
import com.yuketang.helper.network.SessionStatus
import com.yuketang.helper.network.WeChatQrInfo
import com.yuketang.helper.service.ClassroomLiveState
import com.yuketang.helper.service.ClassroomMonitorService
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

data class MainUiState(
    val selectedServer: YktServer = YktServer.CHANGJIANG,
    val accounts: List<UserAccount> = emptyList(),
    val activeUid: String? = null,
    val onLessons: List<OnLessonItem> = emptyList(),
    val allCourses: List<CourseItem> = emptyList(),
    val courseSearchQuery: String = "",
    val coursePage: Int = 1,
    val coursePageSize: Int = 10,
    val isRefreshing: Boolean = false,
    val batchAllAccounts: Boolean = false,
    val autoMonitorEnabled: Boolean = true,
    val autoCheckInOnLesson: Boolean = false,
    val autoLocationCheckIn: Boolean = true,
    val notifyOnProblem: Boolean = true,
    val allowTimeoutRetry: Boolean = true,
    val aiConfig: AiApiConfig = AiApiConfig(),
    val checkInRecords: List<CheckInRecord> = emptyList(),
    val toastMessage: String? = null,
    val showDynamicQrHintLessonId: String? = null,
    // Login modal state
    val showLoginDialog: Boolean = false,
    val weChatQrInfo: WeChatQrInfo? = null,
    val appQrInfo: AppQrInfo? = null,
    val mpQrInfo: MpQrInfo? = null,
    val mpQrImage: ByteArray? = null,
    val loginStatusText: String = "",
    val aiTestResult: String? = null,
    val isTestingAi: Boolean = false,
    val lastRefreshHint: String = "",
    /** 当前账号登录态已失效（需重新登录） */
    val sessionExpired: Boolean = false
) {
    val activeAccount: UserAccount?
        get() = accounts.firstOrNull { it.uid == activeUid }

    val filteredCourses: List<CourseItem>
        get() {
            val q = courseSearchQuery.trim().lowercase()
            val merged = allCourses.map { c ->
                val live = onLessons.firstOrNull { it.courseId == c.courseId }
                if (live != null) c.copy(isOnLesson = true, lessonId = live.lessonId) else c
            }.sortedByDescending { it.isOnLesson }
            if (q.isEmpty()) return merged
            return merged.filter {
                it.name.lowercase().contains(q) ||
                    it.teacherName.lowercase().contains(q) ||
                    it.className.lowercase().contains(q)
            }
        }

    val totalCoursePages: Int
        get() = ((filteredCourses.size + coursePageSize - 1) / coursePageSize).coerceAtLeast(1)

    val pagedCourses: List<CourseItem>
        get() {
            val list = filteredCourses
            val safePage = coursePage.coerceIn(1, totalCoursePages)
            val from = (safePage - 1) * coursePageSize
            val to = (from + coursePageSize).coerceAtMost(list.size)
            return if (from < to) list.subList(from, to) else emptyList()
        }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as YuketangApplication
    private val storage = app.storage
    private val api = app.api
    private val sessionManager = app.sessionManager

    private val _ui = MutableStateFlow(MainUiState())
    val ui: StateFlow<MainUiState> = _ui.asStateFlow()

    val classroomState: StateFlow<ClassroomLiveState> = sessionManager.state

    private var loginPollJob: Job? = null

    init {
        loadFromStorage()
        viewModelScope.launch {
            sessionManager.liveLessons.collect { live ->
                _ui.update { it.copy(onLessons = live) }
            }
        }
        if (storage.autoMonitorEnabled) {
            ClassroomMonitorService.start(app)
        }
        refreshHomeData()
        startForegroundLessonPolling()
    }

    private fun startForegroundLessonPolling() {
        viewModelScope.launch {
            while (isActive) {
                delay(15_000)
                val uid = storage.activeUid
                if (!uid.isNullOrBlank() && !_ui.value.sessionExpired) {
                    val onLessons = api.getOnLesson(uid)
                    sessionManager.updateDetectedLessons(onLessons)
                    _ui.update { it.copy(lastRefreshHint = formatCurrentTime()) }
                }
            }
        }
    }

    private fun formatCurrentTime(): String {
        val cal = java.util.Calendar.getInstance()
        return String.format(
            java.util.Locale.getDefault(),
            "%02d:%02d:%02d 自动检测",
            cal.get(java.util.Calendar.HOUR_OF_DAY),
            cal.get(java.util.Calendar.MINUTE),
            cal.get(java.util.Calendar.SECOND)
        )
    }

    fun loadFromStorage() {
        _ui.update {
            it.copy(
                selectedServer = storage.selectedServer,
                accounts = storage.getAccounts(),
                activeUid = storage.activeUid,
                batchAllAccounts = storage.batchAllAccounts,
                autoMonitorEnabled = storage.autoMonitorEnabled,
                autoCheckInOnLesson = storage.autoCheckInOnLesson,
                autoLocationCheckIn = storage.autoLocationCheckIn,
                notifyOnProblem = storage.notifyOnProblem,
                allowTimeoutRetry = storage.allowTimeoutRetry,
                aiConfig = storage.getAiApiConfig(),
                checkInRecords = storage.getCheckInRecords()
            )
        }
    }

    fun clearToast() {
        _ui.update { it.copy(toastMessage = null) }
    }

    fun dismissDynamicQrHint() {
        _ui.update { it.copy(showDynamicQrHintLessonId = null) }
    }

    private var refreshJob: Job? = null

    fun refreshHomeData() {
        val uid = storage.activeUid ?: return
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _ui.update { it.copy(isRefreshing = true) }
            // 先校验登录态：失效时自动尝试用最后可用 Cookie 恢复，仍失败则明确提示重新登录（而不是静默显示空列表）
            when (api.ensureSession(uid)) {
                SessionStatus.EXPIRED -> {
                    _ui.update {
                        it.copy(
                            isRefreshing = false,
                            sessionExpired = true,
                            toastMessage = "登录已失效，请重新登录"
                        )
                    }
                    return@launch
                }
                SessionStatus.RECOVERED -> {
                    _ui.update { it.copy(sessionExpired = false, toastMessage = "登录态已自动恢复") }
                }
                SessionStatus.VALID -> _ui.update { it.copy(sessionExpired = false) }
                SessionStatus.UNKNOWN -> Unit
            }
            val onLessons = api.getOnLesson(uid)
            sessionManager.updateDetectedLessons(onLessons)
            val courses = api.getLearningCourses(uid)
            // 如果课表里带了 isOnLesson 且不在 onLessons 里，一并合并
            val fromCourses = courses.filter { it.isOnLesson && !it.lessonId.isNullOrBlank() }.map {
                OnLessonItem(
                    courseId = it.courseId,
                    classroomId = it.classroomId,
                    lessonId = it.lessonId!!,
                    courseName = it.name,
                    title = it.className
                )
            }
            if (fromCourses.isNotEmpty()) {
                val merged = (onLessons + fromCourses).distinctBy { it.lessonId }
                sessionManager.updateDetectedLessons(merged)
            }
            _ui.update {
                it.copy(
                    isRefreshing = false,
                    allCourses = courses,
                    lastRefreshHint = formatCurrentTime()
                )
            }
        }
    }

    fun updateCourseSearch(query: String) {
        _ui.update { it.copy(courseSearchQuery = query, coursePage = 1) }
    }

    fun setCoursePage(page: Int) {
        _ui.update { curr ->
            curr.copy(coursePage = page.coerceIn(1, curr.totalCoursePages))
        }
    }

    fun directCheckInAndEnter(lessonId: String, courseName: String) {
        val uid = storage.activeUid
        if (uid.isNullOrBlank()) {
            _ui.update { it.copy(toastMessage = "请先在设置中登录长江雨课堂账号") }
            return
        }
        viewModelScope.launch {
            val targetAccounts = if (storage.batchAllAccounts) storage.getAccounts() else listOfNotNull(ui.value.activeAccount)
            var primarySuccess = false
            var needsDynamicQr = false
            var lastMsg = ""

            for (acc in targetAccounts) {
                when (val res = api.checkIn(acc.uid, lessonId)) {
                    is CheckInResult.Success -> {
                        if (acc.uid == uid) primarySuccess = true
                        storage.addCheckInRecord(
                            CheckInRecord(
                                id = UUID.randomUUID().toString(),
                                lessonId = lessonId,
                                courseName = "$courseName (${acc.name})",
                                method = "直接签到",
                                status = "成功"
                            )
                        )
                    }
                    is CheckInResult.DynamicQrRequired -> {
                        needsDynamicQr = true
                        storage.addCheckInRecord(
                            CheckInRecord(
                                id = UUID.randomUUID().toString(),
                                lessonId = lessonId,
                                courseName = "$courseName (${acc.name})",
                                method = "直接签到",
                                status = "需动态二维码"
                            )
                        )
                    }
                    is CheckInResult.Error -> {
                        lastMsg = res.message
                    }
                }
            }

            _ui.update { it.copy(checkInRecords = storage.getCheckInRecords()) }

            if (primarySuccess) {
                sessionManager.rememberActiveLesson(
                    OnLessonItem(
                        courseId = "",
                        classroomId = "",
                        lessonId = lessonId,
                        courseName = courseName
                    )
                )
                sessionManager.enterLesson(uid, lessonId, courseName)
                _ui.update { it.copy(toastMessage = "签到成功，已进入课堂") }
            } else if (needsDynamicQr) {
                _ui.update { it.copy(showDynamicQrHintLessonId = lessonId) }
            } else {
                _ui.update { it.copy(toastMessage = lastMsg.ifBlank { "签到失败" }) }
            }
        }
    }

    fun scanDynamicQrAndCheckIn(qrContent: String) {
        val uid = storage.activeUid
        if (uid.isNullOrBlank()) {
            _ui.update { it.copy(toastMessage = "请先登录账号") }
            return
        }
        if (qrContent.isBlank()) {
            _ui.update { it.copy(toastMessage = "二维码内容为空") }
            return
        }
        viewModelScope.launch {
            val targetAccounts = if (storage.batchAllAccounts) storage.getAccounts() else listOfNotNull(ui.value.activeAccount)
            var enteredLessonId: String? = null
            var errorMsg = ""

            for (acc in targetAccounts) {
                when (val res = api.scanDynamicQrAndCheckIn(acc.uid, qrContent)) {
                    is CheckInResult.Success -> {
                        if (acc.uid == uid) enteredLessonId = res.lessonId
                        storage.addCheckInRecord(
                            CheckInRecord(
                                id = UUID.randomUUID().toString(),
                                lessonId = res.lessonId,
                                courseName = "动态码课堂 (${acc.name})",
                                method = "动态二维码签到",
                                status = "成功"
                            )
                        )
                    }
                    is CheckInResult.DynamicQrRequired -> {
                        errorMsg = "二维码已过期，请重新扫描大屏最新二维码"
                    }
                    is CheckInResult.Error -> {
                        errorMsg = res.message
                    }
                }
            }

            _ui.update { it.copy(checkInRecords = storage.getCheckInRecords()) }
            if (enteredLessonId != null) {
                val matchedName = ui.value.onLessons.firstOrNull { it.lessonId == enteredLessonId }?.courseName
                    ?: "雨课堂直播"
                sessionManager.rememberActiveLesson(
                    OnLessonItem(
                        courseId = "",
                        classroomId = "",
                        lessonId = enteredLessonId,
                        courseName = matchedName
                    )
                )
                sessionManager.enterLesson(uid, enteredLessonId, matchedName)
                _ui.update { it.copy(toastMessage = "动态二维码签到成功！") }
            } else {
                _ui.update { it.copy(toastMessage = errorMsg.ifBlank { "动态二维码签到失败" }) }
            }
        }
    }

    fun leaveClassroom() {
        sessionManager.leaveLesson()
        refreshHomeData()
    }

    fun refreshClassroomPresentation() {
        sessionManager.refreshCurrentPresentation()
    }

    fun setFollowTeacher(follow: Boolean) {
        sessionManager.setFollowTeacher(follow)
    }

    fun selectSlide(index: Int) {
        sessionManager.selectSlide(index)
    }

    fun selectProblem(problemId: String) {
        sessionManager.selectProblem(problemId)
    }

    fun getDraft(problemId: String): String = storage.getDraft(problemId)

    fun saveDraft(problemId: String, text: String) {
        storage.saveDraft(problemId, text)
    }

    fun getBlankDraft(problemId: String, index: Int): String = storage.getBlankDraft(problemId, index)

    fun saveBlankDraft(problemId: String, index: Int, text: String) {
        storage.saveBlankDraft(problemId, index, text)
    }

    fun dismissNewProblemBanner() {
        sessionManager.dismissNewProblemBanner()
    }

    fun solveProblemWithAi(problemId: String) {
        viewModelScope.launch {
            val res = sessionManager.solveWithAi(problemId)
            res.onFailure { err ->
                _ui.update { it.copy(toastMessage = err.message ?: "AI 解析失败") }
            }
        }
    }

    fun submitProblem(problem: ProblemItem, answers: List<String>, forceRetry: Boolean = false) {
        val uid = storage.activeUid ?: return
        val normalized = answers.map { it.trim() }
        if (normalized.isEmpty() || normalized.all { it.isBlank() }) {
            _ui.update { it.copy(toastMessage = "请先选择或输入答案后再提交") }
            return
        }
        viewModelScope.launch {
            val res = sessionManager.submitProblemAnswer(
                uid = uid,
                problem = problem,
                answers = normalized,
                allowTimeoutRetry = storage.allowTimeoutRetry,
                forceRetry = forceRetry
            )
            _ui.update {
                it.copy(toastMessage = res.getOrElse { e -> e.message ?: "提交失败" })
            }
        }
    }

    // Settings & Account Actions
    fun setServer(server: YktServer) {
        storage.selectedServer = server
        _ui.update { it.copy(selectedServer = server, toastMessage = "已切换至 ${server.label}") }
        refreshHomeData()
    }

    fun switchAccount(uid: String) {
        storage.activeUid = uid
        _ui.update { it.copy(activeUid = uid, sessionExpired = false, allCourses = emptyList()) }
        refreshHomeData()
    }

    fun deleteAccount(uid: String) {
        storage.removeAccount(uid)
        loadFromStorage()
        refreshHomeData()
    }

    fun setBatchAllAccounts(enabled: Boolean) {
        storage.batchAllAccounts = enabled
        _ui.update { it.copy(batchAllAccounts = enabled) }
    }

    fun setAutoMonitor(enabled: Boolean) {
        storage.autoMonitorEnabled = enabled
        _ui.update { it.copy(autoMonitorEnabled = enabled) }
        if (enabled) ClassroomMonitorService.start(app) else ClassroomMonitorService.stop(app)
    }

    fun setAutoCheckInOnLesson(enabled: Boolean) {
        storage.autoCheckInOnLesson = enabled
        _ui.update { it.copy(autoCheckInOnLesson = enabled) }
    }

    fun setAutoLocationCheckIn(enabled: Boolean) {
        storage.autoLocationCheckIn = enabled
        _ui.update { it.copy(autoLocationCheckIn = enabled) }
    }

    fun setNotifyOnProblem(enabled: Boolean) {
        storage.notifyOnProblem = enabled
        _ui.update { it.copy(notifyOnProblem = enabled) }
    }

    fun setAllowTimeoutRetry(enabled: Boolean) {
        storage.allowTimeoutRetry = enabled
        _ui.update { it.copy(allowTimeoutRetry = enabled) }
    }

    fun saveAiConfig(config: AiApiConfig) {
        storage.saveAiApiConfig(config)
        _ui.update { it.copy(aiConfig = config, toastMessage = "AI 配置已保存") }
    }

    fun testAiConnection(config: AiApiConfig) {
        viewModelScope.launch {
            _ui.update { it.copy(isTestingAi = true, aiTestResult = null) }
            val res = app.aiApiClient.testConnection(config)
            _ui.update {
                it.copy(
                    isTestingAi = false,
                    aiTestResult = res.fold(
                        onSuccess = { msg -> "连接成功：$msg" },
                        onFailure = { e -> "连接失败：${e.message}" }
                    )
                )
            }
        }
    }

    // Login Dialog Flows
    fun openLoginDialog() {
        _ui.update { it.copy(showLoginDialog = true, loginStatusText = "请选择登录方式") }
    }

    fun closeLoginDialog() {
        loginPollJob?.cancel()
        _ui.update {
            it.copy(
                showLoginDialog = false,
                weChatQrInfo = null,
                appQrInfo = null,
                mpQrInfo = null,
                mpQrImage = null,
                loginStatusText = ""
            )
        }
    }

    private fun onLoginSucceeded(user: UserAccount, message: String) {
        loadFromStorage()
        _ui.update { it.copy(sessionExpired = false) }
        refreshHomeData()
        closeLoginDialog()
        _ui.update { it.copy(toastMessage = message) }
    }

    /**
     * 雨课堂公众号二维码登录：二维码是公众号带参码，微信里「长按识别」或「扫一扫 → 相册」都能识别，
     * 解决本机无法用另一台手机扫码的问题。二维码过期后自动刷新。
     */
    fun startMpQrLogin() {
        loginPollJob?.cancel()
        loginPollJob = viewModelScope.launch {
            var round = 0
            while (isActive && round < 10) {
                round++
                _ui.update {
                    it.copy(
                        loginStatusText = if (round == 1) "正在获取公众号登录二维码..." else "二维码已过期，正在自动刷新...",
                        mpQrInfo = null,
                        mpQrImage = null
                    )
                }
                var expireAt = Long.MAX_VALUE
                var finished = false
                val result = kotlinx.coroutines.withTimeoutOrNull(10 * 60_000L) {
                    var outcome: Boolean? = null
                    val collector = launch {
                        api.mpQrLoginFlow().collect { ev ->
                            when (ev) {
                                is MpLoginEvent.Qr -> {
                                    expireAt = System.currentTimeMillis() + ev.info.expireSeconds * 1000L
                                    val bytes = api.downloadBytes(ev.info.imageUrl)
                                    _ui.update {
                                        it.copy(
                                            mpQrInfo = ev.info,
                                            mpQrImage = bytes,
                                            loginStatusText = if (bytes != null)
                                                "微信长按识别或保存到相册后用「扫一扫→相册」识别"
                                            else "二维码图片加载失败，请点击刷新"
                                        )
                                    }
                                }
                                is MpLoginEvent.Success -> {
                                    _ui.update { it.copy(loginStatusText = "扫码成功，正在登录...") }
                                    val user = api.completeMpLogin(ev.userId, ev.auth)
                                    if (user != null) {
                                        onLoginSucceeded(user, "登录成功：${user.name}")
                                        outcome = true
                                    } else {
                                        _ui.update { it.copy(loginStatusText = "换取登录态失败，请重试或改用其他方式") }
                                        outcome = false
                                    }
                                    finished = true
                                    cancel()
                                }
                                is MpLoginEvent.Failed -> {
                                    _ui.update { it.copy(loginStatusText = "获取二维码失败：${ev.message}") }
                                    outcome = false
                                    finished = true
                                    cancel()
                                }
                            }
                        }
                    }
                    // 监控过期：到期后结束本轮，外层循环自动刷新
                    while (isActive && collector.isActive) {
                        if (System.currentTimeMillis() > expireAt) {
                            collector.cancel()
                            break
                        }
                        delay(1000)
                    }
                    outcome
                }
                if (finished || result != null) break
            }
        }
    }

    fun startWeChatQrLogin() {
        loginPollJob?.cancel()
        loginPollJob = viewModelScope.launch {
            _ui.update { it.copy(loginStatusText = "正在获取微信登录二维码...", weChatQrInfo = null) }
            val info = api.getWeChatQrLoginInfo()
            if (info == null) {
                _ui.update { it.copy(loginStatusText = "获取微信二维码失败，请重试") }
                return@launch
            }
            _ui.update { it.copy(weChatQrInfo = info, loginStatusText = "请使用微信扫一扫登录") }
            while (isActive) {
                val code = api.pollWeChatQrLogin(info.uuid, info.state)
                when (code) {
                    "408" -> _ui.update { it.copy(loginStatusText = "等待微信扫码...") }
                    "404" -> _ui.update { it.copy(loginStatusText = "已扫码，请在微信上确认授权") }
                    "405" -> {
                        _ui.update { it.copy(loginStatusText = "授权成功，正在获取用户信息...") }
                        val user = api.finalizeTempLoginAndSaveAccount()
                        if (user != null) {
                            loadFromStorage()
                            refreshHomeData()
                            closeLoginDialog()
                            _ui.update { it.copy(toastMessage = "欢迎回来，${user.name}") }
                        } else {
                            _ui.update { it.copy(loginStatusText = "获取用户信息失败，请尝试Cookie导入") }
                        }
                        break
                    }
                    "402", "403" -> {
                        _ui.update { it.copy(loginStatusText = "二维码已过期，请点击刷新") }
                        break
                    }
                    null -> delay(1000)
                }
            }
        }
    }

    fun startAppQrLogin() {
        loginPollJob?.cancel()
        loginPollJob = viewModelScope.launch {
            _ui.update { it.copy(loginStatusText = "正在获取雨课堂二维码...", appQrInfo = null) }
            val info = api.getAppQrLoginInfo()
            if (info == null) {
                _ui.update { it.copy(loginStatusText = "获取二维码失败") }
                return@launch
            }
            _ui.update { it.copy(appQrInfo = info, loginStatusText = "请使用微信/雨课堂扫一扫") }
            while (isActive) {
                val ok = api.pollAppQrLogin(info.token)
                if (ok) {
                    val user = api.finalizeTempLoginAndSaveAccount()
                    if (user != null) {
                        loadFromStorage()
                        refreshHomeData()
                        closeLoginDialog()
                        _ui.update { it.copy(toastMessage = "登录成功：${user.name}") }
                    }
                    break
                }
                delay(500)
            }
        }
    }

    fun importRawCookie(rawCookie: String) {
        if (rawCookie.isBlank()) return
        viewModelScope.launch {
            _ui.update { it.copy(loginStatusText = "正在验证 Cookie...") }
            val normalized = if (!rawCookie.contains("=")) "sessionid=$rawCookie" else rawCookie
            val user = api.importCookieAndFetchUser(normalized)
            if (user != null) {
                loadFromStorage()
                refreshHomeData()
                closeLoginDialog()
                _ui.update { it.copy(toastMessage = "导入成功：${user.name}") }
            } else {
                _ui.update { it.copy(loginStatusText = "Cookie 无效或已过期，请检查后重试") }
            }
        }
    }
}
