package com.yuketang.helper.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.yuketang.helper.YuketangApplication
import com.yuketang.helper.data.CheckInRecord
import com.yuketang.helper.network.CheckInResult
import kotlinx.coroutines.*
import java.util.UUID

class ClassroomMonitorService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val app = YuketangApplication.instance
        startForeground(
            NotificationHelper.KEEPALIVE_NOTIFICATION_ID,
            app.notificationHelper.buildKeepAliveNotification(
                "长江雨课堂助手运行中",
                "正在后台监听开课状态与随堂习题"
            )
        )
        startOnLessonPolling()
    }

    private fun startOnLessonPolling() {
        pollJob?.cancel()
        pollJob = serviceScope.launch {
            val app = YuketangApplication.instance
            val notifiedLessons = mutableSetOf<String>()
            while (isActive) {
                try {
                    val uid = app.storage.activeUid
                    if (!uid.isNullOrBlank()) {
                        val onLessons = app.api.getOnLesson(uid)
                        app.sessionManager.updateDetectedLessons(onLessons)

                        if (!app.sessionManager.state.value.inLesson) {
                            for (lesson in onLessons) {
                                if (app.storage.autoCheckInOnLesson && !notifiedLessons.contains(lesson.lessonId)) {
                                    val res = app.api.checkIn(uid, lesson.lessonId)
                                    when (res) {
                                        is CheckInResult.Success -> {
                                            notifiedLessons.add(lesson.lessonId)
                                            app.sessionManager.rememberActiveLesson(lesson)
                                            app.storage.addCheckInRecord(
                                                CheckInRecord(
                                                    id = UUID.randomUUID().toString(),
                                                    lessonId = lesson.lessonId,
                                                    courseName = lesson.courseName,
                                                    method = "自动免扫码签到",
                                                    status = "成功"
                                                )
                                            )
                                            app.notificationHelper.notifyCheckIn(
                                                "已自动签到并进班",
                                                "${lesson.courseName} 正在上课，已自动连接课堂"
                                            )
                                            withContext(Dispatchers.Main) {
                                                app.sessionManager.enterLesson(uid, lesson.lessonId, lesson.courseName)
                                            }
                                            break
                                        }
                                        is CheckInResult.DynamicQrRequired -> {
                                            notifiedLessons.add(lesson.lessonId)
                                            app.notificationHelper.notifyCheckIn(
                                                "需要扫描动态二维码",
                                                "${lesson.courseName} 已开启动态二维码签到，请打开应用扫码"
                                            )
                                        }
                                        else -> Unit
                                    }
                                } else if (!notifiedLessons.contains(lesson.lessonId)) {
                                    notifiedLessons.add(lesson.lessonId)
                                    app.notificationHelper.notifyCheckIn(
                                        "检测到正在上课",
                                        "${lesson.courseName} 已开课，点击打开应用一键免扫码进班"
                                    )
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                }
                delay(15_000)
            }
        }
    }

    override fun onDestroy() {
        pollJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, ClassroomMonitorService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ClassroomMonitorService::class.java))
        }
    }
}
