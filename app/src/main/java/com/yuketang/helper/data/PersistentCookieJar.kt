package com.yuketang.helper.data

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

class PersistentCookieJar(
    private val storage: AppStorage,
    private val uidProvider: () -> String?
) : CookieJar {

    private val memoryStore = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val uid = uidProvider() ?: "_temp_"
        val existing = loadForUid(uid).toMutableList()
        for (newCookie in cookies) {
            existing.removeAll {
                it.name == newCookie.name && it.domain == newCookie.domain && it.path == newCookie.path
            }
            if (newCookie.expiresAt > System.currentTimeMillis()) {
                existing.add(newCookie)
            }
        }
        saveForUid(uid, existing)
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val uid = uidProvider() ?: "_temp_"
        val now = System.currentTimeMillis()
        val list = loadForUid(uid)
        return list.filter { it.expiresAt > now && it.matches(url) }
    }

    fun copyTempToUid(targetUid: String) {
        val tempCookies = loadForUid("_temp_")
        if (tempCookies.isNotEmpty()) {
            val targetExisting = loadForUid(targetUid).toMutableList()
            for (c in tempCookies) {
                targetExisting.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
                targetExisting.add(c)
            }
            saveForUid(targetUid, targetExisting)
            memoryStore.remove("_temp_")
        }
    }

    fun clearTemp() {
        memoryStore.remove("_temp_")
    }

    fun importRawCookieHeader(uid: String, host: String, rawCookie: String) {
        val cleanHost = host.removePrefix("https://").removePrefix("http://").substringBefore("/")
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

    private fun loadForUid(uid: String): List<Cookie> {
        memoryStore[uid]?.let { return it }
        if (uid == "_temp_") return emptyList()
        val raw = storage.getCookiesJson(uid) ?: return emptyList()
        val loaded = mutableListOf<Cookie>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val builder = Cookie.Builder()
                    .name(obj.getString("name"))
                    .value(obj.getString("value"))
                    .domain(obj.getString("domain"))
                    .path(obj.optString("path", "/"))
                    .expiresAt(obj.optLong("expiresAt", System.currentTimeMillis() + 86400000L))
                if (obj.optBoolean("secure", false)) builder.secure()
                if (obj.optBoolean("httpOnly", false)) builder.httpOnly()
                loaded.add(builder.build())
            }
        } catch (_: Exception) {
        }
        memoryStore[uid] = loaded
        return loaded
    }

    private fun saveForUid(uid: String, cookies: List<Cookie>) {
        memoryStore[uid] = cookies.toMutableList()
        if (uid == "_temp_") return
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
        storage.saveCookiesJson(uid, arr.toString())
    }
}
