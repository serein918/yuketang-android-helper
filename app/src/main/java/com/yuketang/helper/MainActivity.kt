package com.yuketang.helper

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.yuketang.helper.ui.MainViewModel
import com.yuketang.helper.ui.screens.*
import com.yuketang.helper.ui.theme.YuketangTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val qrLauncher = registerForActivityResult(ScanContract()) { result ->
        val contents = result.contents
        if (!contents.isNullOrBlank()) {
            viewModel.scanDynamicQrAndCheckIn(contents)
        }
    }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    override fun onResume() {
        super.onResume()
        viewModel.refreshHomeData()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()

        setContent {
            YuketangTheme {
                val ui by viewModel.ui.collectAsState()
                val classroom by viewModel.classroomState.collectAsState()
                var navIndex by remember { mutableIntStateOf(0) }
                var showClassroomOverlay by remember { mutableStateOf(false) }
                var showAnsweringOverlay by remember { mutableStateOf(false) }

                val pendingProblemCount = classroom.problems.count { it.isUnlocked && !it.isSubmitted }

                LaunchedEffect(classroom.inLesson) {
                    if (classroom.inLesson) {
                        showClassroomOverlay = true
                    } else {
                        showClassroomOverlay = false
                        showAnsweringOverlay = false
                    }
                }

                LaunchedEffect(ui.toastMessage) {
                    ui.toastMessage?.let { msg ->
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                        viewModel.clearToast()
                    }
                }

                if (ui.showDynamicQrHintLessonId != null) {
                    AlertDialog(
                        onDismissRequest = { viewModel.dismissDynamicQrHint() },
                        title = { Text("需要动态二维码签到") },
                        text = { Text("该课堂已开启动态二维码签到，请使用相机扫描教室大屏上的动态二维码。") },
                        confirmButton = {
                            Button(onClick = {
                                viewModel.dismissDynamicQrHint()
                                launchQrScanner()
                            }) {
                                Text("立即扫码")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { viewModel.dismissDynamicQrHint() }) {
                                Text("取消")
                            }
                        }
                    )
                }

                if (showAnsweringOverlay && classroom.inLesson) {
                    ProblemAnsweringScreen(
                        state = classroom,
                        aiEnabled = ui.aiConfig.enabled,
                        allowTimeoutRetry = ui.allowTimeoutRetry,
                        onBackToSlides = {
                            showAnsweringOverlay = false
                            showClassroomOverlay = true
                        },
                        onRefreshPresentation = viewModel::refreshClassroomPresentation,
                        onProblemSelect = viewModel::selectProblem,
                        onSolveWithAi = viewModel::solveProblemWithAi,
                        onSubmitProblem = viewModel::submitProblem,
                        getDraft = viewModel::getDraft,
                        saveDraft = viewModel::saveDraft,
                        getBlankDraft = viewModel::getBlankDraft,
                        saveBlankDraft = viewModel::saveBlankDraft
                    )
                } else if (showClassroomOverlay && classroom.inLesson) {
                    ClassroomScreen(
                        state = classroom,
                        onMinimize = {
                            showClassroomOverlay = false
                            showAnsweringOverlay = false
                        },
                        onExitLesson = {
                            showClassroomOverlay = false
                            showAnsweringOverlay = false
                            viewModel.leaveClassroom()
                        },
                        onRefreshPresentation = viewModel::refreshClassroomPresentation,
                        onFollowTeacherChange = viewModel::setFollowTeacher,
                        onSlideSelect = viewModel::selectSlide,
                        onOpenAnsweringPage = { pid ->
                            if (!pid.isNullOrBlank()) {
                                viewModel.selectProblem(pid)
                            }
                            showClassroomOverlay = false
                            showAnsweringOverlay = true
                        },
                        onDismissNewProblemBanner = viewModel::dismissNewProblemBanner
                    )
                } else {
                    Scaffold(
                        bottomBar = {
                            NavigationBar {
                                NavigationBarItem(
                                    selected = navIndex == 0,
                                    onClick = { navIndex = 0 },
                                    icon = { Icon(Icons.Default.LiveTv, contentDescription = null) },
                                    label = { Text("课堂") }
                                )
                                NavigationBarItem(
                                    selected = navIndex == 1,
                                    onClick = { navIndex = 1 },
                                    icon = {
                                        BadgedBox(
                                            badge = {
                                                if (pendingProblemCount > 0) {
                                                    Badge { Text("$pendingProblemCount") }
                                                }
                                            }
                                        ) {
                                            Icon(Icons.Default.EditNote, contentDescription = null)
                                        }
                                    },
                                    label = { Text("答题") }
                                )
                                NavigationBarItem(
                                    selected = navIndex == 2,
                                    onClick = { navIndex = 2 },
                                    icon = { Icon(Icons.Default.MenuBook, contentDescription = null) },
                                    label = { Text("课程") }
                                )
                                NavigationBarItem(
                                    selected = navIndex == 3,
                                    onClick = { navIndex = 3 },
                                    icon = { Icon(Icons.Default.QrCodeScanner, contentDescription = null) },
                                    label = { Text("签到") }
                                )
                                NavigationBarItem(
                                    selected = navIndex == 4,
                                    onClick = { navIndex = 4 },
                                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                                    label = { Text("设置") }
                                )
                            }
                        }
                    ) { padding ->
                        Box(modifier = Modifier.padding(padding)) {
                            when (navIndex) {
                                0 -> LiveLessonScreen(
                                    ui = ui,
                                    inClassroom = classroom.inLesson,
                                    onRefresh = viewModel::refreshHomeData,
                                    onCheckInLesson = { lesson ->
                                        viewModel.directCheckInAndEnter(lesson.lessonId, lesson.courseName)
                                    },
                                    onEnterActiveClassroom = {
                                        showAnsweringOverlay = false
                                        showClassroomOverlay = true
                                    },
                                    onOpenQrScanner = ::launchQrScanner,
                                    onOpenLogin = {
                                        navIndex = 4
                                        viewModel.openLoginDialog()
                                    },
                                    onToggleMonitor = viewModel::setAutoMonitor
                                )
                                1 -> ProblemAnsweringScreen(
                                    state = classroom,
                                    aiEnabled = ui.aiConfig.enabled,
                                    allowTimeoutRetry = ui.allowTimeoutRetry,
                                    onBackToSlides = if (classroom.inLesson) {
                                        {
                                            showAnsweringOverlay = false
                                            showClassroomOverlay = true
                                        }
                                    } else null,
                                    onRefreshPresentation = viewModel::refreshClassroomPresentation,
                                    onProblemSelect = viewModel::selectProblem,
                                    onSolveWithAi = viewModel::solveProblemWithAi,
                                    onSubmitProblem = viewModel::submitProblem,
                                    getDraft = viewModel::getDraft,
                                    saveDraft = viewModel::saveDraft,
                                    getBlankDraft = viewModel::getBlankDraft,
                                    saveBlankDraft = viewModel::saveBlankDraft
                                )
                                2 -> CourseListScreen(
                                    ui = ui,
                                    onSearchChange = viewModel::updateCourseSearch,
                                    onPageChange = viewModel::setCoursePage,
                                    onCheckInCourse = { course ->
                                        course.lessonId?.let { lid ->
                                            viewModel.directCheckInAndEnter(lid, course.name)
                                        }
                                    }
                                )
                                3 -> CheckInScreen(
                                    ui = ui,
                                    onRefresh = viewModel::refreshHomeData,
                                    onCheckInLesson = { lesson ->
                                        viewModel.directCheckInAndEnter(lesson.lessonId, lesson.courseName)
                                    },
                                    onOpenQrScanner = ::launchQrScanner,
                                    onSubmitQrUrl = viewModel::scanDynamicQrAndCheckIn,
                                    onDirectLessonCheckIn = { lid ->
                                        viewModel.directCheckInAndEnter(lid, "课堂 $lid")
                                    },
                                    onToggleBatchAccounts = viewModel::setBatchAllAccounts
                                )
                                4 -> SettingsScreen(
                                    ui = ui,
                                    onSelectServer = viewModel::setServer,
                                    onOpenLoginDialog = viewModel::openLoginDialog,
                                    onCloseLoginDialog = viewModel::closeLoginDialog,
                                    onStartWeChatLogin = viewModel::startWeChatQrLogin,
                                    onStartAppQrLogin = viewModel::startAppQrLogin,
                                    onStartMpLogin = viewModel::startMpQrLogin,
                                    onImportCookie = viewModel::importRawCookie,
                                    onSwitchAccount = viewModel::switchAccount,
                                    onDeleteAccount = viewModel::deleteAccount,
                                    onSaveAiConfig = viewModel::saveAiConfig,
                                    onTestAiConnection = viewModel::testAiConnection,
                                    onToggleAutoMonitor = viewModel::setAutoMonitor,
                                    onToggleAutoCheckIn = viewModel::setAutoCheckInOnLesson,
                                    onToggleAutoLocationCheckIn = viewModel::setAutoLocationCheckIn,
                                    onToggleNotifyProblem = viewModel::setNotifyOnProblem,
                                    onToggleAllowTimeoutRetry = viewModel::setAllowTimeoutRetry
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun launchQrScanner() {
        val options = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt("请扫描长江雨课堂动态签到二维码")
            setBeepEnabled(true)
            setOrientationLocked(true)
        }
        qrLauncher.launch(options)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
