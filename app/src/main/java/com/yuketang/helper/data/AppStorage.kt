package com.yuketang.helper.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

class AppStorage(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("yuketang_helper_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_SERVER = "server_id"
        private const val KEY_ACTIVE_UID = "active_uid"
        private const val KEY_ACCOUNTS = "accounts_json"
        private const val KEY_DEEPSEEK = "deepseek_config"
        private const val KEY_AI_CONFIG = "ai_api_config"
        private const val KEY_AUTO_MONITOR = "auto_monitor"
        private const val KEY_AUTO_CHECKIN = "auto_checkin"
        private const val KEY_AUTO_LOCATION_CHECKIN = "auto_location_checkin"
        private const val KEY_BATCH_ALL_ACCOUNTS = "batch_all_accounts"
        private const val KEY_NOTIFY_ON_PROBLEM = "notify_on_problem"
        private const val KEY_ALLOW_TIMEOUT_RETRY = "allow_timeout_retry"
        private const val KEY_CHECKIN_RECORDS = "checkin_records"
    }

    var selectedServer: YktServer
        get() = YktServer.fromId(prefs.getString(KEY_SERVER, YktServer.CHANGJIANG.id))
        set(value) = prefs.edit().putString(KEY_SERVER, value.id).apply()

    var activeUid: String?
        get() = prefs.getString(KEY_ACTIVE_UID, null)
        set(value) = prefs.edit().putString(KEY_ACTIVE_UID, value).apply()

    var autoMonitorEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_MONITOR, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_MONITOR, value).apply()

    var autoCheckInOnLesson: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CHECKIN, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_CHECKIN, value).apply()

    var autoLocationCheckIn: Boolean
        get() = prefs.getBoolean(KEY_AUTO_LOCATION_CHECKIN, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_LOCATION_CHECKIN, value).apply()

    var batchAllAccounts: Boolean
        get() = prefs.getBoolean(KEY_BATCH_ALL_ACCOUNTS, false)
        set(value) = prefs.edit().putBoolean(KEY_BATCH_ALL_ACCOUNTS, value).apply()

    var notifyOnProblem: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_ON_PROBLEM, true)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFY_ON_PROBLEM, value).apply()

    var allowTimeoutRetry: Boolean
        get() = prefs.getBoolean(KEY_ALLOW_TIMEOUT_RETRY, true)
        set(value) = prefs.edit().putBoolean(KEY_ALLOW_TIMEOUT_RETRY, value).apply()

    fun getAccounts(): List<UserAccount> {
        val raw = prefs.getString(KEY_ACCOUNTS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { idx ->
                val obj = arr.getJSONObject(idx)
                UserAccount(
                    uid = obj.optString("uid"),
                    name = obj.optString("name", "未知用户"),
                    avatar = obj.optString("avatar", ""),
                    phone = obj.optString("phone", ""),
                    school = obj.optString("school", "")
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveAccount(account: UserAccount) {
        val list = getAccounts().toMutableList()
        val idx = list.indexOfFirst { it.uid == account.uid }
        if (idx >= 0) {
            list[idx] = account
        } else {
            list.add(account)
        }
        saveAccounts(list)
        if (activeUid.isNullOrBlank()) {
            activeUid = account.uid
        }
    }

    fun removeAccount(uid: String) {
        val list = getAccounts().filterNot { it.uid == uid }
        saveAccounts(list)
        prefs.edit().remove("cookies_$uid").remove("cookies_backup_$uid").apply()
        if (activeUid == uid) {
            activeUid = list.firstOrNull()?.uid
        }
    }

    private fun saveAccounts(list: List<UserAccount>) {
        val arr = JSONArray()
        list.forEach { acc ->
            arr.put(JSONObject().apply {
                put("uid", acc.uid)
                put("name", acc.name)
                put("avatar", acc.avatar)
                put("phone", acc.phone)
                put("school", acc.school)
            })
        }
        prefs.edit().putString(KEY_ACCOUNTS, arr.toString()).apply()
    }

    fun getCookiesJson(uid: String): String? = prefs.getString("cookies_$uid", null)

    fun saveCookiesJson(uid: String, json: String) {
        // 使用 commit 同步落盘，避免进程被系统回收时最新 Cookie 丢失
        prefs.edit().putString("cookies_$uid", json).commit()
    }

    fun getCookiesBackup(uid: String): String? = prefs.getString("cookies_backup_$uid", null)

    fun saveCookiesBackup(uid: String, json: String) {
        prefs.edit().putString("cookies_backup_$uid", json).apply()
    }

    fun getAiApiConfig(): AiApiConfig {
        val raw = prefs.getString(KEY_AI_CONFIG, null)
        if (!raw.isNullOrBlank()) {
            return try {
                val obj = JSONObject(raw)
                AiApiConfig(
                    enabled = obj.optBoolean("enabled", false),
                    providerId = obj.optString("providerId", AiProviderPreset.DEEPSEEK.id),
                    apiKey = obj.optString("apiKey", ""),
                    baseUrl = obj.optString("baseUrl", AiProviderPreset.DEEPSEEK.defaultBaseUrl),
                    model = obj.optString("model", "deepseek-chat"),
                    autoAnswerEnabled = obj.optBoolean("autoAnswerEnabled", false),
                    submitDelaySec = obj.optInt("submitDelaySec", 5),
                    systemPrompt = obj.optString(
                        "systemPrompt",
                        "你是高校课堂随堂测验助手。请结合题目、选项和课件文本，给出准确简洁的答案，并严格按JSON格式返回。"
                    )
                )
            } catch (_: Exception) {
                AiApiConfig()
            }
        }
        // Migrate legacy DeepSeekConfig if present
        val legacyRaw = prefs.getString(KEY_DEEPSEEK, null) ?: return AiApiConfig()
        return try {
            val obj = JSONObject(legacyRaw)
            val legacyKey = obj.optString("apiKey", "")
            AiApiConfig(
                enabled = legacyKey.isNotBlank(),
                providerId = AiProviderPreset.DEEPSEEK.id,
                apiKey = legacyKey,
                baseUrl = obj.optString("baseUrl", AiProviderPreset.DEEPSEEK.defaultBaseUrl),
                model = obj.optString("model", "deepseek-chat"),
                autoAnswerEnabled = obj.optBoolean("autoAnswerEnabled", false),
                submitDelaySec = obj.optInt("submitDelaySec", 5),
                systemPrompt = obj.optString(
                    "systemPrompt",
                    "你是高校课堂随堂测验助手。请结合题目、选项和课件文本，给出准确简洁的答案，并严格按JSON格式返回。"
                )
            )
        } catch (_: Exception) {
            AiApiConfig()
        }
    }

    fun saveAiApiConfig(config: AiApiConfig) {
        val obj = JSONObject().apply {
            put("enabled", config.enabled)
            put("providerId", config.providerId)
            put("apiKey", config.apiKey)
            put("baseUrl", config.baseUrl)
            put("model", config.model)
            put("autoAnswerEnabled", config.autoAnswerEnabled)
            put("submitDelaySec", config.submitDelaySec)
            put("systemPrompt", config.systemPrompt)
        }
        prefs.edit().putString(KEY_AI_CONFIG, obj.toString()).apply()
    }

    fun getDraft(problemId: String): String =
        prefs.getString("draft_$problemId", "") ?: ""

    fun saveDraft(problemId: String, text: String) {
        prefs.edit().putString("draft_$problemId", text).apply()
    }

    fun getBlankDraft(problemId: String, index: Int): String =
        prefs.getString("draft_blank_${problemId}_$index", "") ?: ""

    fun saveBlankDraft(problemId: String, index: Int, text: String) {
        prefs.edit().putString("draft_blank_${problemId}_$index", text).apply()
    }

    fun getCheckInRecords(): List<CheckInRecord> {
        val raw = prefs.getString(KEY_CHECKIN_RECORDS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { idx ->
                val obj = arr.getJSONObject(idx)
                CheckInRecord(
                    id = obj.optString("id"),
                    lessonId = obj.optString("lessonId"),
                    courseName = obj.optString("courseName"),
                    method = obj.optString("method"),
                    status = obj.optString("status"),
                    timestamp = obj.optLong("timestamp", 0L)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addCheckInRecord(record: CheckInRecord) {
        val list = getCheckInRecords().toMutableList()
        list.add(0, record)
        val trimmed = list.take(50)
        val arr = JSONArray()
        trimmed.forEach { rec ->
            arr.put(JSONObject().apply {
                put("id", rec.id)
                put("lessonId", rec.lessonId)
                put("courseName", rec.courseName)
                put("method", rec.method)
                put("status", rec.status)
                put("timestamp", rec.timestamp)
            })
        }
        prefs.edit().putString(KEY_CHECKIN_RECORDS, arr.toString()).apply()
    }
}
