package com.yuketang.helper.data

enum class YktServer(
    val id: String,
    val label: String,
    val host: String,
    val wsHost: String
) {
    CHANGJIANG(
        id = "changjiang",
        label = "长江雨课堂",
        host = "https://changjiang.yuketang.cn",
        wsHost = "wss://changjiang.yuketang.cn/wsapp/"
    ),
    YUKETANG(
        id = "yuketang",
        label = "雨课堂",
        host = "https://www.yuketang.cn",
        wsHost = "wss://www.yuketang.cn/wsapp/"
    ),
    PRO(
        id = "pro",
        label = "荷塘雨课堂",
        host = "https://pro.yuketang.cn",
        wsHost = "wss://pro.yuketang.cn/wsapp/"
    ),
    HUANGHE(
        id = "huanghe",
        label = "黄河雨课堂",
        host = "https://huanghe.yuketang.cn",
        wsHost = "wss://huanghe.yuketang.cn/wsapp/"
    );

    companion object {
        fun fromId(id: String?): YktServer =
            entries.firstOrNull { it.id == id } ?: CHANGJIANG
    }
}

data class UserAccount(
    val uid: String,
    val name: String,
    val avatar: String = "",
    val phone: String = "",
    val school: String = ""
)

data class CourseItem(
    val courseId: String,
    val classroomId: String,
    val name: String,
    val teacherName: String = "",
    val cover: String = "",
    val className: String = "",
    val isOnLesson: Boolean = false,
    val lessonId: String? = null
)

data class OnLessonItem(
    val courseId: String,
    val classroomId: String,
    val lessonId: String,
    val courseName: String,
    val title: String = ""
)

enum class ProblemType(val id: Int, val label: String) {
    SINGLE(1, "单选题"),
    MULTIPLE(2, "多选题"),
    POLLING(3, "投票题"),
    FILL_BLANK(4, "填空题"),
    SHORT_ANSWER(5, "主观题"),
    JUDGEMENT(6, "判断题");

    companion object {
        fun fromId(id: Int): ProblemType =
            entries.firstOrNull { it.id == id } ?: SINGLE
    }
}

data class ProblemOption(
    val key: String,
    val value: String
)

data class ProblemBlank(
    val num: Int,
    val score: Int = 0
)

data class ProblemItem(
    val problemId: String,
    val problemType: Int,
    val body: String,
    val score: Int = 0,
    val options: List<ProblemOption> = emptyList(),
    val blanks: List<ProblemBlank> = emptyList(),
    val answers: List<String> = emptyList(),
    val limitSec: Int = 0,
    val dt: Long = 0L,
    val slideIndex: Int = 0,
    val slideTextContext: String = "",
    val slideImageUrl: String = "",
    val isUnlocked: Boolean = false,
    val unlockTimeMs: Long = 0L,
    val remainingSec: Int = 0,
    val isTimedOut: Boolean = false,
    val isSubmitted: Boolean = false,
    val isLateSubmitted: Boolean = false,
    val submittedSummary: String = "",
    val aiAnswer: List<String> = emptyList(),
    val aiExplanation: String = "",
    val isAiSolving: Boolean = false,
    val aiError: String? = null
)

data class SlideItem(
    val id: String,
    val index: Int,
    val cover: String,
    val thumbnail: String,
    val shapesText: String = "",
    val note: String = "",
    val problem: ProblemItem? = null
)

data class PresentationData(
    val id: String,
    val title: String,
    val width: Int = 720,
    val height: Int = 540,
    val slides: List<SlideItem> = emptyList()
)

data class TimelineEvent(
    val id: String,
    val type: String,
    val code: String? = null,
    val title: String,
    val subtitle: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val slideIndex: Int? = null,
    val problemId: String? = null,
    val presentationId: String? = null,
    val limitSec: Int? = null
)

enum class AiProviderPreset(
    val id: String,
    val label: String,
    val defaultBaseUrl: String,
    val suggestedModels: List<String>
) {
    DEEPSEEK(
        id = "deepseek",
        label = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com/v1/chat/completions",
        suggestedModels = listOf("deepseek-chat", "deepseek-reasoner")
    ),
    OPENAI(
        id = "openai",
        label = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1/chat/completions",
        suggestedModels = listOf("gpt-4o-mini", "gpt-4o", "o3-mini")
    ),
    QWEN(
        id = "qwen",
        label = "通义千问",
        defaultBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions",
        suggestedModels = listOf("qwen-plus", "qwen-max", "qwen-turbo")
    ),
    ZHIPU(
        id = "zhipu",
        label = "智谱 GLM",
        defaultBaseUrl = "https://open.bigmodel.cn/api/paas/v4/chat/completions",
        suggestedModels = listOf("glm-4-flash", "glm-4-plus", "glm-4-air")
    ),
    MOONSHOT(
        id = "moonshot",
        label = "Kimi",
        defaultBaseUrl = "https://api.moonshot.cn/v1/chat/completions",
        suggestedModels = listOf("moonshot-v1-8k", "moonshot-v1-32k")
    ),
    GEMINI(
        id = "gemini",
        label = "Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
        suggestedModels = listOf("gemini-2.5-flash", "gemini-2.5-pro")
    ),
    CUSTOM(
        id = "custom",
        label = "自定义 OpenAI 兼容",
        defaultBaseUrl = "",
        suggestedModels = emptyList()
    );

    companion object {
        fun fromId(id: String?): AiProviderPreset =
            entries.firstOrNull { it.id == id } ?: DEEPSEEK
    }
}

data class AiApiConfig(
    val enabled: Boolean = false,
    val providerId: String = AiProviderPreset.DEEPSEEK.id,
    val apiKey: String = "",
    val baseUrl: String = AiProviderPreset.DEEPSEEK.defaultBaseUrl,
    val model: String = "deepseek-chat",
    val autoAnswerEnabled: Boolean = false,
    val submitDelaySec: Int = 5,
    val systemPrompt: String = "你是高校课堂随堂测验助手。请结合题目、选项和课件文本，给出准确简洁的答案，并严格按JSON格式返回。"
)

data class CheckInRecord(
    val id: String,
    val lessonId: String,
    val courseName: String,
    val method: String,
    val status: String,
    val timestamp: Long = System.currentTimeMillis()
)
