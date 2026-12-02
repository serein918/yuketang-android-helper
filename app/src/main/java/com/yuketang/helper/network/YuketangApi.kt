package com.yuketang.helper.network

import com.yuketang.helper.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

sealed class CheckInResult {
    data class Success(val lessonId: String, val bearerToken: String, val lessonToken: String) : CheckInResult()
    data class DynamicQrRequired(val lessonId: String) : CheckInResult()
    data class Error(val code: Int, val message: String) : CheckInResult()
}

data class WeChatQrInfo(
    val uuid: String,
    val state: String,
    val qrImageUrl: String
)

data class AppQrInfo(
    val qrContent: String,
    val qrImage: String,
    val token: String
)

data class LessonTokens(
    val bearerToken: String,
    val lessonToken: String,
    val useWebClient: Boolean = true
)

data class PresentationFetchResult(
    val data: PresentationData?,
    val error: String? = null
)

class YuketangApi(
    private val storage: AppStorage,
    private val cookieJar: PersistentCookieJar,
    private val setTempCookieMode: (Boolean) -> Unit
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private val longPollClient: OkHttpClient = client.newBuilder()
        .readTimeout(40, TimeUnit.SECONDS)
        .build()

    private val lessonTokens = ConcurrentHashMap<String, LessonTokens>()

    private fun baseUrl(): String = storage.selectedServer.host

    fun getLessonTokens(uid: String): LessonTokens? = lessonTokens[uid]

    private fun Request.Builder.addYktHeaders(
        bearerToken: String? = null,
        webClient: Boolean = false
    ): Request.Builder {
        if (webClient) {
            header("user-agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
            header("accept", "application/json, text/plain, */*")
            header("xtbz", "ykt")
            header("x-client", "web")
            header("xt-agent", "web")
            header("referer", "${baseUrl()}/web")
        } else {
            header("user-agent", "Android")
            header("brand", "google Pixel 9 Pro")
            header("xtua", "client=app&tag=1.3.3&platform=Android")
            header("accept", "application/json")
            header("isphysicaldevice", "true")
            header("xtbz", "ykt")
            header("x-client", "app")
        }
        if (!bearerToken.isNullOrBlank()) {
            header("authorization", "Bearer $bearerToken")
        }
        return this
    }

    private suspend fun <T> withAccount(uid: String?, block: suspend () -> T): T {
        val prev = storage.activeUid
        return try {
            if (uid != null && uid != prev) {
                storage.activeUid = uid
            }
            block()
        } finally {
            if (uid != null && uid != prev) {
                storage.activeUid = prev
            }
        }
    }

    suspend fun getWeChatQrLoginInfo(): WeChatQrInfo? = withContext(Dispatchers.IO) {
        try {
            cookieJar.clearTemp()
            setTempCookieMode(true)
            val authReq = Request.Builder()
                .url("${baseUrl()}/api/v3/user/login/wechat-auth-param")
                .addYktHeaders()
                .post("{}".toRequestBody(jsonMedia))
                .build()
            val authResp = client.newCall(authReq).execute()
            val authBody = authResp.body?.string() ?: return@withContext null
            val authJson = JSONObject(authBody)
            if (authJson.optInt("code", -1) != 0) return@withContext null
            val data = authJson.getJSONObject("data")
            val appId = data.getString("appId")
            val state = data.getString("state")
            val redirectUri = URLEncoder.encode(
                "${data.getString("redirectUri")}?path=%2Fauthorize%2Fwx-qrlogin%3Fsuccess%3D1",
                "UTF-8"
            )
            val qrUrl = "https://open.weixin.qq.com/connect/qrconnect" +
                "?appid=$appId&scope=snsapi_login&redirect_uri=$redirectUri" +
                "&state=$state&login_type=jssdk&self_redirect=true&f=xml"
            val qrReq = Request.Builder().url(qrUrl).get().build()
            val qrResp = client.newCall(qrReq).execute()
            val xml = qrResp.body?.string() ?: return@withContext null
            val match = Regex("<uuid><!\\[CDATA\\[(.+?)]]></uuid>", RegexOption.DOT_MATCHES_ALL).find(xml)
            val uuid = match?.groupValues?.getOrNull(1) ?: return@withContext null
            WeChatQrInfo(
                uuid = uuid,
                state = state,
                qrImageUrl = "https://open.weixin.qq.com/connect/qrcode/$uuid"
            )
        } catch (_: Exception) {
            null
        } finally {
            setTempCookieMode(false)
        }
    }

    /** Returns wx_errcode: "408" waiting, "404" scanned, "405" authorized, "402"/"403" expired */
    suspend fun pollWeChatQrLogin(uuid: String, state: String): String? = withContext(Dispatchers.IO) {
        try {
            setTempCookieMode(true)
            val req = Request.Builder()
                .url("https://lp.open.weixin.qq.com/connect/l/qrconnect?uuid=$uuid")
                .get()
                .build()
            val resp = longPollClient.newCall(req).execute()
            val html = resp.body?.string() ?: return@withContext null
            val errCode = Regex("""window\.wx_errcode=(\d+)""").find(html)?.groupValues?.getOrNull(1)
            val wxCode = Regex("""window\.wx_code='(.+?)'""").find(html)?.groupValues?.getOrNull(1)
            if (errCode == "405" && !wxCode.isNullOrBlank()) {
                val cbUrl = "${baseUrl()}/api/v3/user/login/wechat-web-callback" +
                    "?path=${URLEncoder.encode("/authorize/wx-qrlogin?success=1", "UTF-8")}" +
                    "&code=${URLEncoder.encode(wxCode, "UTF-8")}" +
                    "&state=${URLEncoder.encode(state, "UTF-8")}"
                val cbReq = Request.Builder().url(cbUrl).addYktHeaders().get().build()
                client.newCall(cbReq).execute().close()
            }
            errCode
        } catch (_: Exception) {
            null
        } finally {
            setTempCookieMode(false)
        }
    }

    suspend fun getAppQrLoginInfo(): AppQrInfo? = withContext(Dispatchers.IO) {
        try {
            cookieJar.clearTemp()
            setTempCookieMode(true)
            val req = Request.Builder()
                .url("${baseUrl()}/api/v3/user/login/pre-info")
                .addYktHeaders()
                .get()
                .build()
            val resp = client.newCall(req).execute()
            val body = resp.body?.string() ?: return@withContext null
            val json = JSONObject(body)
            if (json.optInt("code", -1) != 0) return@withContext null
            val data = json.getJSONObject("data")
            AppQrInfo(
                qrContent = data.optString("qrContent"),
                qrImage = data.optString("qrImage"),
                token = data.optString("token")
            )
        } catch (_: Exception) {
            null
        } finally {
            setTempCookieMode(false)
        }
    }

    suspend fun pollAppQrLogin(token: String): Boolean = withContext(Dispatchers.IO) {
        try {
            setTempCookieMode(true)
            val payload = JSONObject().put("token", token).toString()
            val req = Request.Builder()
                .url("${baseUrl()}/api/v3/user/login")
                .addYktHeaders()
                .post(payload.toRequestBody(jsonMedia))
                .build()
            val resp = longPollClient.newCall(req).execute()
            val body = resp.body?.string() ?: return@withContext false
            val json = JSONObject(body)
            json.optInt("code", -1) == 0
        } catch (_: Exception) {
            false
        } finally {
            setTempCookieMode(false)
        }
    }

    suspend fun finalizeTempLoginAndSaveAccount(): UserAccount? = withContext(Dispatchers.IO) {
        try {
            setTempCookieMode(true)
            val req = Request.Builder()
                .url("${baseUrl()}/v/course_meta/user_info")
                .addYktHeaders()
                .get()
                .build()
            val resp = client.newCall(req).execute()
            val body = resp.body?.string() ?: return@withContext null
            val user = parseUserProfile(body) ?: return@withContext null
            cookieJar.copyTempToUid(user.uid)
            storage.saveAccount(user)
            storage.activeUid = user.uid
            user
        } catch (_: Exception) {
            null
        } finally {
            setTempCookieMode(false)
        }
    }

    suspend fun importCookieAndFetchUser(rawCookie: String): UserAccount? = withContext(Dispatchers.IO) {
        try {
            val tempId = "_import_" + System.currentTimeMillis()
            cookieJar.importRawCookieHeader(tempId, baseUrl(), rawCookie)
            val user = withAccount(tempId) {
                val req = Request.Builder()
                    .url("${baseUrl()}/v/course_meta/user_info")
                    .addYktHeaders()
                    .get()
                    .build()
                val resp = client.newCall(req).execute()
                val body = resp.body?.string() ?: return@withAccount null
                parseUserProfile(body)
            } ?: return@withContext null
            cookieJar.importRawCookieHeader(user.uid, baseUrl(), rawCookie)
            storage.saveAccount(user)
            storage.activeUid = user.uid
            user
        } catch (_: Exception) {
            null
        }
    }

    private fun parseUserProfile(body: String): UserAccount? {
        return try {
            val json = JSONObject(body)
            val profile = json.optJSONObject("data")?.optJSONObject("user_profile") ?: return null
            val uid = profile.opt("user_id")?.toString() ?: return null
            if (uid.isBlank() || uid == "null") return null
            val avatar = profile.optString("avatar").ifBlank { profile.optString("avatar_96") }
            UserAccount(
                uid = uid,
                name = profile.optString("name", "未知用户"),
                avatar = avatar,
                phone = profile.optString("phone_number", ""),
                school = profile.optString("school", "")
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun getLearningCourses(uid: String? = storage.activeUid): List<CourseItem> =
        withContext(Dispatchers.IO) {
            withAccount(uid) {
                try {
                    val req = Request.Builder()
                        .url("${baseUrl()}/v/course_meta/learning_list/")
                        .addYktHeaders()
                        .get()
                        .build()
                    val resp = client.newCall(req).execute()
                    val body = resp.body?.string() ?: return@withAccount emptyList()
                    val json = JSONObject(body)
                    val arr = json.optJSONArray("data") ?: return@withAccount emptyList()
                    val list = mutableListOf<CourseItem>()
                    for (i in 0 until arr.length()) {
                        val item = arr.getJSONObject(i)
                        val course = item.optJSONObject("course")
                        val teacher = item.optJSONObject("teacher")
                        val status = item.optInt("status", 0)
                        val lessonId = item.optString("lesson_id")
                            .ifBlank { item.optString("on_lesson_id") }
                            .ifBlank { item.optString("lessonId") }
                            .takeIf { it.isNotBlank() && it != "null" && it != "0" }
                        val isOn = item.optBoolean("is_on_lesson", false) || status == 1 || lessonId != null
                        list.add(
                            CourseItem(
                                courseId = item.optString("course_id", course?.optString("id") ?: ""),
                                classroomId = item.optString("classroom_id", ""),
                                name = item.optString("course_name", course?.optString("name") ?: "未命名课程"),
                                teacherName = teacher?.optString("name") ?: item.optString("teacher_name", ""),
                                cover = course?.optString("cover") ?: item.optString("cover", ""),
                                className = item.optString("name", ""),
                                isOnLesson = isOn,
                                lessonId = lessonId
                            )
                        )
                    }
                    list
                } catch (_: Exception) {
                    emptyList()
                }
            }
        }

    suspend fun getOnLesson(uid: String? = storage.activeUid): List<OnLessonItem> =
        withContext(Dispatchers.IO) {
            withAccount(uid) {
                val merged = linkedMapOf<String, OnLessonItem>()

                // 1. /api/v3/classroom/on-lesson-upcoming-exam (Web 端常用)
                fetchOnLessonFromPath("/api/v3/classroom/on-lesson-upcoming-exam", webClient = true)
                    .forEach { merged.putIfAbsent(it.lessonId, it) }

                // 2. /api/v3/classroom/on-lesson (Web 头 + App 头双尝试)
                fetchOnLessonFromPath("/api/v3/classroom/on-lesson", webClient = true)
                    .forEach { merged.putIfAbsent(it.lessonId, it) }
                fetchOnLessonFromPath("/api/v3/classroom/on-lesson", webClient = false)
                    .forEach { merged.putIfAbsent(it.lessonId, it) }

                // 3. /v/course_meta/on_lesson_courses (旧版/小程序常用)
                fetchOnLessonFromPath("/v/course_meta/on_lesson_courses", webClient = true)
                    .forEach { merged.putIfAbsent(it.lessonId, it) }

                // 4. /v2/api/web/courses/list?identity=2 (兜底从课表筛选 status==1 或含 lesson_id 的课程)
                if (merged.isEmpty()) {
                    fetchOnLessonFromCourseList()
                        .forEach { merged.putIfAbsent(it.lessonId, it) }
                }

                merged.values.toList()
            }
        }

    private fun fetchOnLessonFromPath(path: String, webClient: Boolean): List<OnLessonItem> {
        return try {
            val req = Request.Builder()
                .url("${baseUrl()}$path")
                .addYktHeaders(webClient = webClient)
                .get()
                .build()
            val resp = client.newCall(req).execute()
            val body = resp.body?.string() ?: return emptyList()
            val json = JSONObject(body)
            val ok = json.optInt("code", -999) == 0 || json.optInt("error_code", -999) == 0 || json.optBoolean("success", false)
            if (!ok) return emptyList()

            val dataObj = json.optJSONObject("data")
            val candidates = listOfNotNull(
                dataObj?.optJSONArray("onLessonClassrooms"),
                dataObj?.optJSONArray("on_lesson_classrooms"),
                dataObj?.optJSONArray("on_lessons"),
                dataObj?.optJSONArray("courses"),
                dataObj?.optJSONArray("list"),
                json.optJSONArray("data")
            )
            val result = mutableListOf<OnLessonItem>()
            for (arr in candidates) {
                result.addAll(parseOnLessonItems(arr))
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun fetchOnLessonFromCourseList(): List<OnLessonItem> {
        return try {
            val req = Request.Builder()
                .url("${baseUrl()}/v2/api/web/courses/list?identity=2")
                .addYktHeaders(webClient = true)
                .get()
                .build()
            val resp = client.newCall(req).execute()
            val body = resp.body?.string() ?: return emptyList()
            val json = JSONObject(body)
            val dataObj = json.optJSONObject("data") ?: return emptyList()
            val arr = dataObj.optJSONArray("list")
                ?: dataObj.optJSONArray("courses")
                ?: return emptyList()
            val filtered = JSONArray()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val status = item.optInt("status", 0)
                val isOn = item.optBoolean("is_on_lesson", false) || item.optBoolean("isOnLesson", false)
                val lid = extractNonBlank(item, "lessonId", "lesson_id", "on_lesson_id", "onLessonId")
                if ((status == 1 || isOn) && lid.isNotBlank()) {
                    filtered.put(item)
                }
            }
            parseOnLessonItems(filtered)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseOnLessonItems(arr: JSONArray?): List<OnLessonItem> {
        if (arr == null) return emptyList()
        val list = mutableListOf<OnLessonItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val lessonId = extractNonBlank(obj, "lessonId", "lesson_id", "on_lesson_id", "onLessonId")
            if (lessonId.isBlank()) continue
            val courseObj = obj.optJSONObject("course")
            val courseId = extractNonBlank(obj, "courseId", "course_id")
                .ifBlank { courseObj?.let { extractNonBlank(it, "id", "courseId", "course_id") } ?: "" }
            val classroomId = extractNonBlank(obj, "classroomId", "classroom_id")
            val courseName = extractNonBlank(obj, "courseName", "course_name", "name")
                .ifBlank { courseObj?.let { extractNonBlank(it, "name", "course_name") } ?: "" }
                .ifBlank { extractNonBlank(obj, "classroomName", "classroom_name") }
                .ifBlank { "正在上课的课程" }
            val title = extractNonBlank(obj, "title", "lesson_title", "lessonTitle", "classroomName", "classroom_name")
            list.add(
                OnLessonItem(
                    courseId = courseId,
                    classroomId = classroomId,
                    lessonId = lessonId,
                    courseName = courseName,
                    title = title
                )
            )
        }
        return list
    }

    private fun extractNonBlank(obj: JSONObject, vararg keys: String): String {
        for (k in keys) {
            if (!obj.has(k) || obj.isNull(k)) continue
            val v = obj.opt(k)?.toString()?.trim() ?: ""
            if (v.isNotBlank() && v != "null" && v != "0") return v
        }
        return ""
    }

    /**
     * 免扫码直进课堂：
     * 参考工小湖协议思路，已选课学生凭本地 session 直接换取课堂凭据，
     * 依次尝试 Web 端 (source=5)、小程序端 (source=1) 与 App 端 (source=21/5) 签到策略，
     * 避免因 source 参数差异被误判为需要扫动态二维码。
     */
    suspend fun checkIn(uid: String, lessonId: String): CheckInResult = withContext(Dispatchers.IO) {
        withAccount(uid) {
            val strategies = listOf(
                Triple(
                    JSONObject().apply {
                        put("source", 5)
                        put("lessonId", lessonId)
                    },
                    true,
                    "web-5"
                ),
                Triple(
                    JSONObject().apply {
                        put("source", 1)
                        put("lessonId", lessonId)
                        put("joinIfNotIn", false)
                    },
                    true,
                    "miniapp-1"
                ),
                Triple(
                    JSONObject().apply {
                        put("source", 21)
                        put("lessonId", lessonId)
                        put("joinIfNotIn", true)
                    },
                    false,
                    "app-21"
                ),
                Triple(
                    JSONObject().apply {
                        put("source", 5)
                        put("lessonId", lessonId)
                        put("joinIfNotIn", false)
                    },
                    false,
                    "app-5"
                )
            )
            var sawDynamicQr = false
            var lastError: CheckInResult.Error? = null

            for ((payloadObj, useWebHeaders, _) in strategies) {
                try {
                    val req = Request.Builder()
                        .url("${baseUrl()}/api/v3/lesson/checkin")
                        .addYktHeaders(webClient = useWebHeaders)
                        .post(payloadObj.toString().toRequestBody(jsonMedia))
                        .build()
                    val resp = client.newCall(req).execute()
                    val body = resp.body?.string() ?: continue
                    val json = JSONObject(body)
                    val dataObj = json.optJSONObject("data")
                    val authHeader = (resp.header("set-auth") ?: "")
                        .ifBlank { dataObj?.optString("auth") ?: "" }
                        .ifBlank { dataObj?.optString("token") ?: "" }
                    val code = json.optInt("code", -1)
                    when (code) {
                        0 -> {
                            val lessonToken = dataObj?.optString("lessonToken")
                                ?.ifBlank { dataObj.optString("lesson_token") }
                                ?: ""
                            if (authHeader.isNotBlank() && lessonToken.isNotBlank()) {
                                lessonTokens[uid] = LessonTokens(authHeader, lessonToken, useWebHeaders)
                            }
                            return@withAccount CheckInResult.Success(lessonId, authHeader, lessonToken)
                        }
                        50070 -> {
                            sawDynamicQr = true
                        }
                        else -> {
                            lastError = CheckInResult.Error(code, json.optString("msg", "签到失败 ($code)"))
                        }
                    }
                } catch (e: Exception) {
                    lastError = CheckInResult.Error(-1, e.message ?: "网络异常")
                }
            }

            if (sawDynamicQr) {
                CheckInResult.DynamicQrRequired(lessonId)
            } else {
                lastError ?: CheckInResult.Error(-1, "签到失败")
            }
        }
    }

    suspend fun scanDynamicQrAndCheckIn(uid: String, qrCodeUrl: String): CheckInResult =
        withContext(Dispatchers.IO) {
            withAccount(uid) {
                val trimmed = qrCodeUrl.trim()
                try {
                    val payload = JSONObject().put("url", trimmed).toString()
                    val req = Request.Builder()
                        .url("${baseUrl()}/api/v3/app/scan")
                        .addYktHeaders()
                        .post(payload.toRequestBody(jsonMedia))
                        .build()
                    val resp = client.newCall(req).execute()
                    val body = resp.body?.string() ?: ""
                    val json = if (body.isNotBlank()) JSONObject(body) else null
                    val code = json?.optInt("code", -1) ?: -1
                    val scannedLessonId = if (code == 0) {
                        json?.optJSONObject("data")?.optString("value") ?: ""
                    } else {
                        ""
                    }
                    val fallbackLessonId = Regex("""(?:lesson_id|lessonId)=([0-9]+)""")
                        .find(trimmed)?.groupValues?.getOrNull(1) ?: ""
                    val lessonId = scannedLessonId.ifBlank { fallbackLessonId }
                    if (lessonId.isBlank()) {
                        val msg = json?.optString("msg")?.ifBlank { "二维码解析失败 ($code)" } ?: "未解析到课堂ID"
                        return@withAccount CheckInResult.Error(code, msg)
                    }
                    checkIn(uid, lessonId)
                } catch (e: Exception) {
                    val fallbackLessonId = Regex("""(?:lesson_id|lessonId)=([0-9]+)""")
                        .find(trimmed)?.groupValues?.getOrNull(1)
                    if (!fallbackLessonId.isNullOrBlank()) {
                        checkIn(uid, fallbackLessonId)
                    } else {
                        CheckInResult.Error(-1, e.message ?: "扫码请求失败")
                    }
                }
            }
        }

    suspend fun getLocationCheckInEligibility(uid: String): JSONObject? = withContext(Dispatchers.IO) {
        withAccount(uid) {
            try {
                val bearer = lessonTokens[uid]?.bearerToken ?: return@withAccount null
                val req = Request.Builder()
                    .url("${baseUrl()}/api/v3/lesson/location-checkin/eligibility")
                    .addYktHeaders(bearer)
                    .get()
                    .build()
                val resp = client.newCall(req).execute()
                val body = resp.body?.string() ?: return@withAccount null
                JSONObject(body).optJSONObject("data")
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun submitLocationCheckIn(
        uid: String,
        lessonId: String,
        lat: Double,
        lng: Double,
        address: String
    ): JSONObject? = withContext(Dispatchers.IO) {
        withAccount(uid) {
            try {
                val bearer = lessonTokens[uid]?.bearerToken ?: return@withAccount null
                val payload = JSONObject().apply {
                    put("lat", lat.toString())
                    put("lng", lng.toString())
                    put("lessonId", lessonId)
                    put("source", 27)
                    put("address", address)
                }.toString()
                val req = Request.Builder()
                    .url("${baseUrl()}/api/v3/lesson/location-checkin/submit")
                    .addYktHeaders(bearer)
                    .post(payload.toRequestBody(jsonMedia))
                    .build()
                val resp = client.newCall(req).execute()
                val body = resp.body?.string() ?: return@withAccount null
                JSONObject(body)
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun fetchPresentation(uid: String, presentationId: String): PresentationFetchResult =
        withContext(Dispatchers.IO) {
            withAccount(uid) {
                val tokens = lessonTokens[uid]
                    ?: return@withAccount PresentationFetchResult(null, "缺少课堂鉴权 Token")
                val modes = listOf(tokens.useWebClient, !tokens.useWebClient)
                var lastError = "获取课件失败"

                for (webMode in modes) {
                    try {
                        val req = Request.Builder()
                            .url("${baseUrl()}/api/v3/lesson/presentation/fetch?presentation_id=$presentationId")
                            .addYktHeaders(bearerToken = tokens.bearerToken, webClient = webMode)
                            .get()
                            .build()
                        val resp = client.newCall(req).execute()
                        resp.header("set-auth")?.takeIf { it.isNotBlank() }?.let { newAuth ->
                            lessonTokens[uid] = tokens.copy(bearerToken = newAuth, useWebClient = webMode)
                        }
                        val body = resp.body?.string()
                        if (body.isNullOrBlank()) {
                            lastError = "课件接口返回空响应 (HTTP ${resp.code})"
                            continue
                        }
                        val root = JSONObject(body)
                        val code = root.optInt("code", 0)
                        val data = root.optJSONObject("data")?.let {
                            it.optJSONObject("presentation") ?: it
                        }
                        if (code != 0 || data == null) {
                            lastError = root.optString("msg").ifBlank { "课件接口错误 (code=$code, HTTP ${resp.code})" }
                            continue
                        }
                        val slidesArr = data.optJSONArray("slides") ?: JSONArray()
                        val slides = mutableListOf<SlideItem>()
                        for (i in 0 until slidesArr.length()) {
                            val s = slidesArr.getJSONObject(i)
                            val shapesArr = s.optJSONArray("shapes")
                            val shapesTextBuilder = StringBuilder()
                            if (shapesArr != null) {
                                for (j in 0 until shapesArr.length()) {
                                    val shape = shapesArr.optJSONObject(j) ?: continue
                                    val t = extractNonBlank(shape, "Text", "text", "content")
                                    if (t.isNotBlank()) shapesTextBuilder.append(t).append("\n")
                                }
                            }
                            val slideIdx = s.optInt("index", i + 1)
                            val coverUrl = extractNonBlank(s, "cover", "Cover", "url")
                            val thumbUrl = extractNonBlank(s, "thumbnail", "Thumbnail", "thumb")
                            val probObj = s.optJSONObject("problem")
                                ?: s.optJSONArray("problems")?.optJSONObject(0)
                            val problem = probObj?.let {
                                parseProblem(it, slideIdx, shapesTextBuilder.toString(), coverUrl.ifBlank { thumbUrl })
                            }
                            slides.add(
                                SlideItem(
                                    id = extractNonBlank(s, "id", "slide_id", "slideId"),
                                    index = slideIdx,
                                    cover = coverUrl,
                                    thumbnail = thumbUrl,
                                    shapesText = shapesTextBuilder.toString().trim(),
                                    note = s.optString("note", ""),
                                    problem = problem
                                )
                            )
                        }
                        val presData = PresentationData(
                            id = presentationId,
                            title = extractNonBlank(data, "title", "name").ifBlank { "课堂课件" },
                            width = data.optInt("width", 720),
                            height = data.optInt("height", 540),
                            slides = slides
                        )
                        return@withAccount PresentationFetchResult(presData, null)
                    } catch (e: Exception) {
                        lastError = e.message ?: "课件请求异常"
                    }
                }
                PresentationFetchResult(null, lastError)
            }
        }

    private fun parseProblem(
        obj: JSONObject,
        slideIndex: Int,
        slideText: String,
        slideImageUrl: String
    ): ProblemItem {
        val optionsArr = obj.optJSONArray("options")
        val options = mutableListOf<ProblemOption>()
        if (optionsArr != null) {
            for (i in 0 until optionsArr.length()) {
                val o = optionsArr.optJSONObject(i) ?: continue
                val key = extractNonBlank(o, "key", "label", "id").ifBlank { ('A' + i).toString() }
                val value = extractNonBlank(o, "value", "content", "text", "body")
                options.add(ProblemOption(key, value))
            }
        }
        val blanksArr = obj.optJSONArray("blanks")
        val blanks = mutableListOf<ProblemBlank>()
        if (blanksArr != null) {
            for (i in 0 until blanksArr.length()) {
                val b = blanksArr.optJSONObject(i) ?: continue
                blanks.add(ProblemBlank(b.optInt("num", i + 1), b.optInt("score", 0)))
            }
        }
        val answersArr = obj.optJSONArray("answers") ?: obj.optJSONArray("result")
        val answers = mutableListOf<String>()
        if (answersArr != null) {
            for (i in 0 until answersArr.length()) {
                val v = answersArr.opt(i)?.toString()?.trim() ?: ""
                if (v.isNotBlank() && v != "null") answers.add(v)
            }
        }
        val probId = extractNonBlank(obj, "problemId", "problem_id", "id")
        val probType = when {
            obj.has("problemType") -> obj.optInt("problemType", 1)
            obj.has("problem_type") -> obj.optInt("problem_type", 1)
            else -> 1
        }
        val bodyText = extractNonBlank(obj, "body", "title", "content")
        return ProblemItem(
            problemId = probId,
            problemType = probType,
            body = bodyText,
            score = obj.optInt("score", 0),
            options = options,
            blanks = blanks,
            answers = answers,
            dt = obj.optLong("dt", 0L),
            slideIndex = slideIndex,
            slideTextContext = slideText,
            slideImageUrl = slideImageUrl,
            isSubmitted = answers.isNotEmpty()
        )
    }

    suspend fun submitAnswer(
        uid: String,
        problemId: String,
        problemType: Int,
        options: List<String> = emptyList(),
        content: String = "",
        retry: Boolean = false,
        dt: Long? = null
    ): JSONObject? = withContext(Dispatchers.IO) {
        withAccount(uid) {
            val tokens = lessonTokens[uid] ?: return@withAccount null
            val path = if (retry) "/api/v3/lesson/problem/retry" else "/api/v3/lesson/problem/answer"
            val rawDt = dt ?: System.currentTimeMillis()
            val ts = if (rawDt in 1L..9_999_999_999L) rawDt * 1000L else rawDt
            val resultValue: Any = if (problemType == 5) {
                JSONObject().apply {
                    put("content", content)
                    put("pics", JSONArray())
                    put("videos", JSONArray())
                }
            } else {
                JSONArray(options)
            }
            val item = JSONObject().apply {
                put("problemId", problemId)
                put("dt", ts)
                put("problemType", problemType)
                put("result", resultValue)
                if (retry) {
                    put("retry_times", JSONObject.NULL)
                }
            }
            val payload = if (retry) {
                JSONObject().put("problems", JSONArray().put(item)).toString()
            } else {
                item.toString()
            }

            var lastJson: JSONObject? = null
            for (webMode in listOf(tokens.useWebClient, !tokens.useWebClient)) {
                try {
                    val req = Request.Builder()
                        .url("${baseUrl()}$path")
                        .addYktHeaders(bearerToken = tokens.bearerToken, webClient = webMode)
                        .post(payload.toRequestBody(jsonMedia))
                        .build()
                    val resp = client.newCall(req).execute()
                    resp.header("set-auth")?.takeIf { it.isNotBlank() }?.let { newAuth ->
                        lessonTokens[uid] = tokens.copy(bearerToken = newAuth, useWebClient = webMode)
                    }
                    val body = resp.body?.string() ?: continue
                    val json = JSONObject(body)
                    lastJson = json
                    if (json.optInt("code", -1) == 0) {
                        return@withAccount json
                    }
                    if (resp.code != 401 && resp.code != 403) {
                        // 若非鉴权类错误，仍尝试另一种模式一次后返回
                        continue
                    }
                } catch (_: Exception) {
                }
            }
            lastJson
        }
    }
}
