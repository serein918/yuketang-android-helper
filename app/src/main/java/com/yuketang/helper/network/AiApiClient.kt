package com.yuketang.helper.network

import com.yuketang.helper.data.AiApiConfig
import com.yuketang.helper.data.AiProviderPreset
import com.yuketang.helper.data.ProblemItem
import com.yuketang.helper.data.ProblemType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AiSolveResult(
    val answers: List<String>,
    val explanation: String
)

/**
 * 通用 OpenAI Chat Completions 兼容客户端。
 * 支持 DeepSeek、OpenAI、通义千问、智谱 GLM、Kimi、Gemini 及任意自定义中转 API。
 */
class AiApiClient {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun resolveEndpoint(config: AiApiConfig): String {
        val raw = config.baseUrl.trim().ifBlank {
            AiProviderPreset.fromId(config.providerId).defaultBaseUrl
                .ifBlank { "https://api.openai.com/v1/chat/completions" }
        }.trimEnd('/')
        return if (raw.endsWith("/chat/completions", ignoreCase = true)) {
            raw
        } else if (raw.endsWith("/v1", ignoreCase = true) || raw.endsWith("/v4", ignoreCase = true) || raw.endsWith("/openai", ignoreCase = true)) {
            "$raw/chat/completions"
        } else {
            "$raw/v1/chat/completions"
        }
    }

    private fun resolveModel(config: AiApiConfig): String {
        return config.model.trim().ifBlank {
            AiProviderPreset.fromId(config.providerId).suggestedModels.firstOrNull() ?: "gpt-4o-mini"
        }
    }

    suspend fun testConnection(config: AiApiConfig): Result<String> = withContext(Dispatchers.IO) {
        if (config.apiKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("请先填写 API Key"))
        }
        try {
            val endpoint = resolveEndpoint(config)
            val body = JSONObject().apply {
                put("model", resolveModel(config))
                put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "请回复OK")))
                put("max_tokens", 16)
            }.toString()
            val req = Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer ${config.apiKey.trim()}")
                .header("Content-Type", "application/json")
                .post(body.toRequestBody(jsonMedia))
                .build()
            val resp = client.newCall(req).execute()
            val respStr = resp.body?.string() ?: ""
            if (!resp.isSuccessful) {
                return@withContext Result.failure(Exception("HTTP ${resp.code}: $respStr"))
            }
            val content = JSONObject(respStr)
                .optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content") ?: "连接成功"
            Result.success(content.trim())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun solveProblem(
        config: AiApiConfig,
        problem: ProblemItem
    ): Result<AiSolveResult> = withContext(Dispatchers.IO) {
        if (!config.enabled) {
            return@withContext Result.failure(IllegalStateException("AI 辅助答题未启用"))
        }
        if (config.apiKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("未配置 AI API Key"))
        }
        try {
            val typeLabel = ProblemType.fromId(problem.problemType).label
            val promptBuilder = StringBuilder()
            promptBuilder.append("题型：").append(typeLabel).append(" (problemType=").append(problem.problemType).append(")\n")
            promptBuilder.append("题干：").append(problem.body.ifBlank { "（题干可能在课件图片中，请结合课件上下文作答）" }).append("\n")
            if (problem.options.isNotEmpty()) {
                promptBuilder.append("选项：\n")
                problem.options.forEach { opt ->
                    promptBuilder.append("${opt.key}. ${opt.value}\n")
                }
            }
            if (problem.blanks.isNotEmpty()) {
                promptBuilder.append("填空数量：").append(problem.blanks.size).append("\n")
            }
            if (problem.slideTextContext.isNotBlank()) {
                promptBuilder.append("\n当前课件页文本参考：\n").append(problem.slideTextContext.take(1500)).append("\n")
            }
            promptBuilder.append(
                """
                
                请严格返回合法 JSON（不要 Markdown 代码块），格式如下：
                {"answers": ["..."], "explanation": "简要解析"}
                规则：
                1. 单选题/投票题/判断题：answers 返回单个选项字母，如 ["A"] 或 ["true"]/["false"]（若有选项key则严格使用选项key，如 "A"、"B"）。
                2. 多选题：answers 返回所有正确选项key数组，如 ["A", "C"]。
                3. 填空题：answers 按顺序返回每个空的答案字符串数组，长度与填空数量一致。
                4. 主观题：answers 返回包含1个完整作答文本元素的数组。
                """.trimIndent()
            )

            val messages = JSONArray()
                .put(JSONObject().put("role", "system").put("content", config.systemPrompt))
                .put(JSONObject().put("role", "user").put("content", promptBuilder.toString()))

            val payload = JSONObject().apply {
                put("model", resolveModel(config))
                put("messages", messages)
                put("temperature", 0.2)
            }.toString()

            val req = Request.Builder()
                .url(resolveEndpoint(config))
                .header("Authorization", "Bearer ${config.apiKey.trim()}")
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody(jsonMedia))
                .build()

            val resp = client.newCall(req).execute()
            val respStr = resp.body?.string() ?: return@withContext Result.failure(Exception("AI 接口返回空响应"))
            if (!resp.isSuccessful) {
                return@withContext Result.failure(Exception("AI API 错误 (${resp.code}): $respStr"))
            }

            val rawContent = JSONObject(respStr)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")

            val cleaned = cleanJsonFence(rawContent)
            val parsed = JSONObject(cleaned)
            val ansArr = parsed.optJSONArray("answers") ?: JSONArray()
            val answers = mutableListOf<String>()
            for (i in 0 until ansArr.length()) {
                val v = ansArr.optString(i).trim()
                if (v.isNotEmpty()) answers.add(v)
            }
            val explanation = parsed.optString("explanation", "")
            if (answers.isEmpty()) {
                return@withContext Result.failure(Exception("AI 未返回有效答案：$cleaned"))
            }
            Result.success(AiSolveResult(answers, explanation))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun cleanJsonFence(raw: String): String {
        var s = raw.trim()
        if (s.startsWith("```")) {
            s = s.removePrefix("```json").removePrefix("```JSON").removePrefix("```").trim()
            if (s.endsWith("```")) {
                s = s.removeSuffix("```").trim()
            }
        }
        val start = s.indexOf('{')
        val end = s.lastIndexOf('}')
        return if (start >= 0 && end > start) s.substring(start, end + 1) else s
    }
}
