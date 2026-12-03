package com.yuketang.helper.data

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * 多账号隔离的持久化 CookieJar。
 *
 * 旧实现依赖全局可变的 `tempMode` 标志与临时改写 `storage.activeUid` 来决定 Cookie 归属，
 * 登录长轮询、前台 15s 轮询、后台监听服务并发请求时会互相串号：
 * 匿名请求返回的新 sessionid 可能被写进已登录账号的 Cookie，导致“第二天打开就拿不到课程，必须重新登录”。
 *
 * 新实现：
 * 1. 通过协程感知的 ThreadLocal（[scopeKey]）为每次请求显式指定 Cookie 归属，不再修改全局状态；
 * 2. 每次校验登录有效后保存一份“最后可用”快照，会话被意外覆盖/本地过期时可自动回滚恢复。
 */
class PersistentCookieJar(
    private val storage: AppStorage,
    private val uidProvider: () -> String?
) : CookieJar {

    companion object {
        const val TEMP = "_temp_"

        /** 当前协程/线程上的 Cookie 归属 key，配合 `scopeKey.asContextElement(uid)` 使用 */
        val scopeKey: ThreadLocal<String?> = ThreadLocal()

        private val AUTH_COOKIE_NAMES = setOf("sessionid", "csrftoken")
    }

    private val memoryStore = ConcurrentHashMap<String, MutableList<Cookie>>()
    private val lock = Any()

    private fun currentKey(): String = scopeKey.get() ?: uidProvider() ?: TEMP

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        saveInto(currentKey(), cookies)
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> = loadFor(currentKey(), url)

    /** 绑定到固定 key 的 CookieJar 视图（用于 WebSocket 等回调不在调用线程上的场景） */
    fun scoped(key: String): CookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = saveInto(key, cookies)
        override fun loadForRequest(url: HttpUrl): List<Cookie> = loadFor(key, url)
    }

    private fun saveInto(key: String, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        synchronized(lock) {
            val existing = loadForUid(key).toMutableList()
            val now = System.currentTimeMillis()
            for (newCookie in cookies) {
                existing.removeAll {
                    it.name == newCookie.name && it.domain == newCookie.domain && it.path == newCookie.path
                }
                if (newCookie.expiresAt > now) {
                    existing.add(newCookie)
                }
            }
            saveForUid(key, existing)
        }
    }

    private fun loadFor(key: String, url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        return loadForUid(key).filter { it.expiresAt > now && it.matches(url) }
    }

    fun hasAuthCookie(uid: String): Boolean {
        val now = System.currentTimeMillis()
        return loadForUid(uid).any { it.name == "sessionid" && it.expiresAt > now && it.value.isNotBlank() }
    }

    fun copyTempToUid(targetUid: String) {
        synchronized(lock) {
            val tempCookies = loadForUid(TEMP)
            if (tempCookies.isNotEmpty()) {
                val targetExisting = loadForUid(targetUid).toMutableList()
                for (c in tempCookies) {
                    targetExisting.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
                    targetExisting.add(c)
                }
                saveForUid(targetUid, targetExisting)
                memoryStore.remove(TEMP)
            }
        }
    }

    fun clearTemp() {
        memoryStore.remove(TEMP)
    }

    /** 记录当前（已验证可用的）Cookie 为最后可用快照 */
    fun snapshot(uid: String) {
        val list = loadForUid(uid)
        if (list.none { it.name == "sessionid" }) return
        storage.saveCookiesBackup(uid, encode(list))
    }

    /**
     * 用最后可用快照覆盖当前 Cookie。本地 expiresAt 已过期的鉴权 Cookie 也会被延期后重新发送，
     * 由服务端判定是否仍然有效。返回 true 表示确实做了恢复（快照存在且与当前不同）。
     */
    fun restoreBackup(uid: String): Boolean {
        val raw = storage.getCookiesBackup(uid) ?: return false
        val backup = decode(raw, keepExpired = true)
        if (backup.isEmpty()) return false
        synchronized(lock) {
            val current = loadForUid(uid).toMutableList()
            val extendedExpiry = System.currentTimeMillis() + 30L * 24 * 3600 * 1000
            var changed = false
            for (b in backup) {
                val fixed = if (b.expiresAt <= System.currentTimeMillis() && b.name in AUTH_COOKIE_NAMES) {
                    rebuild(b, extendedExpiry)
                } else b
                val old = current.firstOrNull { it.name == fixed.name && it.domain == fixed.domain && it.path == fixed.path }
                if (old == null || old.value != fixed.value || old.expiresAt <= System.currentTimeMillis()) {
                    changed = true
                }
                current.removeAll { it.name == fixed.name && it.domain == fixed.domain && it.path == fixed.path }
                current.add(fixed)
            }
            if (changed) saveForUid(uid, current)
            return changed
        }
    }

    fun importRawCookieHeader(uid: String, host: String, rawCookie: String) {
        val cleanHost = host.removePrefix("https://").removePrefix("http://").substringBefore("/")
        synchronized(lock) {
            val list = loadForUid(uid).toMutableList()
            val parts = rawCookie.split(";")
            for (part in parts) {
                val trimmed = part.trim()
                val eqIdx = trimmed.indexOf('=')
                if (eqIdx > 0) {
                    val name = trimmed.substring(0, eqIdx).trim()
                    val value = trimmed.substring(eqIdx + 1).trim()
                    val cookie = Cookie.Builder()
                        .name(name)
                        .value(value)
                        .domain(cleanHost)
                        .path("/")
                        .expiresAt(System.currentTimeMillis() + 30L * 24 * 3600 * 1000)
                        .build()
                    list.removeAll { it.name == name && it.domain == cleanHost }
                    list.add(cookie)
                }
            }
            saveForUid(uid, list)
        }
    }

    private fun rebuild(c: Cookie, expiresAt: Long): Cookie {
        val b = Cookie.Builder()
            .name(c.name)
            .value(c.value)
            .domain(c.domain)
            .path(c.path)
            .expiresAt(expiresAt)
        if (c.secure) b.secure()
        if (c.httpOnly) b.httpOnly()
        return b.build()
    }

    private fun loadForUid(uid: String): List<Cookie> {
        memoryStore[uid]?.let { return it.toList() }
        if (uid == TEMP) return emptyList()
        val raw = storage.getCookiesJson(uid) ?: return emptyList()
        val loaded = decode(raw, keepExpired = false)
        memoryStore[uid] = loaded.toMutableList()
        return loaded
    }

    private fun saveForUid(uid: String, cookies: List<Cookie>) {
        memoryStore[uid] = cookies.toMutableList()
        if (uid == TEMP) return
        storage.saveCookiesJson(uid, encode(cookies))
    }

    private fun encode(cookies: List<Cookie>): String {
        val arr = JSONArray()
        cookies.forEach { c ->
            arr.put(JSONObject().apply {
                put("name", c.name)
                put("value", c.value)
                put("domain", c.domain)
                put("path", c.path)
                put("expiresAt", c.expiresAt)
                put("secure", c.secure)
                put("httpOnly", c.httpOnly)
            })
        }
        return arr.toString()
    }

    private fun decode(raw: String, keepExpired: Boolean): List<Cookie> {
        val loaded = mutableListOf<Cookie>()
        try {
            val arr = JSONArray(raw)
            val now = System.currentTimeMillis()
            for (i in 0 until arr.length()) {
                try {
                    val obj = arr.getJSONObject(i)
                    val expiresAt = obj.optLong("expiresAt", now + 86400000L)
                    if (!keepExpired && expiresAt <= now) continue
                    val builder = Cookie.Builder()
                        .name(obj.getString("name"))
                        .value(obj.getString("value"))
                        .domain(obj.getString("domain"))
                        .path(obj.optString("path", "/"))
                        .expiresAt(expiresAt.coerceAtLeast(1L))
                    if (obj.optBoolean("secure", false)) builder.secure()
                    if (obj.optBoolean("httpOnly", false)) builder.httpOnly()
                    loaded.add(builder.build())
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
        return loaded
    }
}
