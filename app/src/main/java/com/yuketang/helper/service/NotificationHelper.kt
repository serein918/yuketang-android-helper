package com.yuketang.helper.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.yuketang.helper.MainActivity
import com.yuketang.helper.R

class NotificationHelper(private val context: Context) {
    companion object {
        const val CHANNEL_KEEPALIVE = "ykt_keepalive"
        const val CHANNEL_PROBLEM = "ykt_problem"
        const val CHANNEL_CHECKIN = "ykt_checkin"
        const val CHANNEL_PICK = "ykt_random_pick"
        const val KEEPALIVE_NOTIFICATION_ID = 1001
    }

    fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_KEEPALIVE,
                    "课堂后台保活",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "保持雨课堂实时连接与自动监听"
                }
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_PROBLEM,
                    "随堂习题通知",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "老师发布随堂习题时立即提醒"
                    enableVibration(true)
                }
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_CHECKIN,
                    "签到状态通知",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "直接签到、位置签到与动态二维码签到结果"
                }
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_PICK,
                    "随机点名提醒",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "雨课堂随机点名选中提醒"
                    enableVibration(true)
                }
            )
        }
    }

    private fun mainPendingIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun buildKeepAliveNotification(title: String, text: String): Notification {
        return NotificationCompat.Builder(context, CHANNEL_KEEPALIVE)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(mainPendingIntent())
            .build()
    }

    fun updateKeepAliveNotification(title: String, text: String) {
        if (!hasPermission()) return
        NotificationManagerCompat.from(context)
            .notify(KEEPALIVE_NOTIFICATION_ID, buildKeepAliveNotification(title, text))
    }

    fun notifyProblem(title: String, body: String, idOffset: Int = 0) {
        post(CHANNEL_PROBLEM, 2000 + ((idOffset and 0x7fffffff) % 500), title, body, NotificationCompat.PRIORITY_HIGH)
    }

    fun notifyCheckIn(title: String, body: String) {
        post(CHANNEL_CHECKIN, 3000 + (System.currentTimeMillis() % 500).toInt(), title, body, NotificationCompat.PRIORITY_DEFAULT)
    }

    fun notifyRandomPick(title: String, body: String) {
        post(CHANNEL_PICK, 4000, title, body, NotificationCompat.PRIORITY_HIGH)
    }

    private fun post(channelId: String, id: Int, title: String, body: String, priority: Int) {
        if (!hasPermission()) return
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(priority)
            .setAutoCancel(true)
            .setContentIntent(mainPendingIntent())
            .build()
        NotificationManagerCompat.from(context).notify(id, notification)
    }

    private fun hasPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
