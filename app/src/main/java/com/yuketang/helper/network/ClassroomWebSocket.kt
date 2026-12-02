package com.yuketang.helper.network

import android.os.Handler
import android.os.Looper
import com.yuketang.helper.data.YktServer
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

class ClassroomWebSocket(
    private val client: OkHttpClient,
    private val server: YktServer,
    private val uid: String,
    private val lessonId: String,
    private val lessonToken: String,
    private val onMessage: (JSONObject) -> Unit,
    private val onStatusChange: (Boolean, String?) -> Unit
) {
    private var webSocket: WebSocket? = null
    @Volatile
    private var manualClose = false
    @Volatile
    private var reconnectAttempts = 0
    private val maxReconnectAttempts = 5
    private val mainHandler = Handler(Looper.getMainLooper())

    fun connect() {
        manualClose = false
        val request = Request.Builder()
            .url(server.wsHost)
            .header("User-Agent", "Android")
            .build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                reconnectAttempts = 0
                onStatusChange(true, null)
                val hello = JSONObject().apply {
                    put("op", "hello")
                    put("userid", uid)
                    put("role", "student")
                    put("auth", lessonToken)
                    put("lessonid", lessonId)
                }
                webSocket.send(hello.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val json = JSONObject(text)
                    onMessage(json)
                } catch (_: Exception) {
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                onStatusChange(false, reason.ifBlank { null })
                scheduleReconnect()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!manualClose) {
                    onStatusChange(false, t.message ?: "WebSocket 连接断开")
                    scheduleReconnect()
                }
            }
        })
    }

    private fun scheduleReconnect() {
        if (manualClose || reconnectAttempts >= maxReconnectAttempts) return
        reconnectAttempts++
        mainHandler.postDelayed({
            if (!manualClose) {
                connect()
            }
        }, 3000L)
    }

    fun close() {
        manualClose = true
        mainHandler.removeCallbacksAndMessages(null)
        try {
            val leave = JSONObject().apply {
                put("op", "leavelesson")
                put("lessonid", lessonId)
            }
            webSocket?.send(leave.toString())
        } catch (_: Exception) {
        }
        webSocket?.close(1000, "User left lesson")
        webSocket = null
        onStatusChange(false, null)
    }
}
