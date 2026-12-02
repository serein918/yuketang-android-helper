# 长江雨课堂助手 (Yuketang Android Helper)

一款基于 **Kotlin + Jetpack Compose + Material 3** 开发的轻量级 Android 雨课堂客户端，参考 `course_helper` 与 `工小湖` 的协议及交互思路设计，聚焦解决原生网页/小程序卡顿、后排扫码困难、切后台断联、倒计时归零锁死交卷、弹题遮挡课件等痛点。

> 详细图文版操作手册可同时查看仓库根目录的 [使用说明.txt](./使用说明.txt)。

---

## 核心特性

1. **多服务器支持 & 三种登录方式**
   - 支持 **长江雨课堂** (`changjiang.yuketang.cn`)、**雨课堂** (`www.yuketang.cn`)、**荷塘雨课堂** (`pro.yuketang.cn`)、**黄河雨课堂** (`huanghe.yuketang.cn`)。
   - 支持 **微信扫码（长轮询零延迟跳转）**、**雨课堂 APP 扫码**、**Cookie 导入**，并支持多账号保存、切换与同步签到。

2. **免扫码直进课堂 & 自动开课监听**
   - 聚合探测多个雨课堂开课接口（`on-lesson-upcoming-exam`、`on-lesson`、`on_lesson_courses`、`courses/list`），前后台每 15 秒自动刷新开课状态。
   - 正式选课学生直接凭本地登录凭据换取课堂 Token 免扫码进班；支持「检测到开课免扫码自动进班」与位置签到自动响应。
   - 保留 **动态二维码相机扫码 / 链接粘贴** 作为旁听或强制校验场景的备用入口。

3. **独立随堂答题页（做题不遮挡课件）**
   - 底部导航栏设有独立 **「答题」** Tab（带未交已发题数量角标），也可从课件页一键跳转。
   - 支持提前预览课件中的随堂题目；支持 **单选、多选、投票、判断、填空、主观题** 全题型手动答题。
   - 支持展开并点击放大对应 PPT 课件原图；填空与主观题本地实时自动保存草稿防丢。

4. **完善的超时补交 (Retry) 机制**
   - 按题目维度独立追踪解锁时间与剩余倒计时；**倒计时结束后绝不锁死输入框与提交按钮**。
   - 全局独立开启「支持超时自动补交 (Retry)」，正常提交失败时自动回退 `/api/v3/lesson/problem/retry`，并提供显式 **强制超时补交** 按钮。

5. **可选的多模型 AI 辅助/自动答题（不局限于 DeepSeek）**
   - 默认关闭，纯手动答题零干扰。
   - 开启后兼容所有 **OpenAI Chat Completions** 协议接口，内置 **DeepSeek、OpenAI、通义千问、智谱 GLM、Kimi、Gemini、自定义兼容接口** 预设，模型名称支持自由编辑。
   - 支持「手动点击 AI 解析（仅填充建议与解析）」与「收到习题自动延迟交卷」两种模式。

6. **流畅的 PPT 课件浏览 & 后台保活**
   - 课程列表支持实时搜索与分页加载；课堂内采用 `HorizontalPager` 分页浏览课件，支持缩略图导航与全屏 **双指无级缩放 / 拖动平移 / 双击复原**。
   - 课堂 WebSocket 断线自动重连；点左上角返回可**最小化保持听课**，切回主页或答题页不断连；右上角提供独立的「退出」按钮。

---

## 界面导航一览

| 底部 Tab | 主要功能 |
| :--- | :--- |
| **课堂** | 实时显示正在上课的课程、免扫码一键进班、快捷扫动态码、最小化后一键重回课堂 |
| **答题** | 独立全屏随堂答题页、查看对应课件原图、手动答题、草稿防丢、超时补交、可选 AI 解析 |
| **课程** | 我的全部课程列表、按名称/教师/班级搜索、分页浏览、上课中课程置顶直达 |
| **签到** | 正在上课一键签到、相机扫动态二维码、粘贴二维码链接签到、Lesson ID 直接签到、多账号同步、签到记录 |
| **设置** | 多账号管理、雨课堂服务器切换、可选 AI 自动答题配置、超时补交/后台保活/自动进班/通知开关 |

---

## 技术栈与目录结构

- **语言与架构**：Kotlin 1.9 + Coroutines + StateFlow + MVVM
- **UI 框架**：Jetpack Compose + Material 3 (`compose-bom:2024.06.00`)
- **网络与图片**：OkHttp 4.12 (HTTP + WebSocket + 持久化 CookieJar)、Coil 2.6
- **扫码**：ZXing Android Embedded 4.3

```text
app/src/main/java/com/yuketang/helper/
├── MainActivity.kt                  # 单 Activity 入口与 5-Tab / 课堂 / 答题导航
├── YuketangApplication.kt           # 全局依赖装配
├── data/
│   ├── Models.kt                    # 课程、题目、AI 配置预设等数据模型
│   ├── AppStorage.kt                # 本地 SharedPreferences 与草稿持久化
│   └── PersistentCookieJar.kt       # 多账号隔离的持久化 CookieJar
├── network/
│   ├── YuketangApi.kt               # 雨课堂登录、开课探测、免扫码签到、课件与交卷接口
│   ├── ClassroomWebSocket.kt        # 课堂实时 WebSocket 与断线自动重连
│   └── AiApiClient.kt               # 通用 OpenAI 兼容 AI 解析客户端
├── service/
│   ├── ClassroomSessionManager.kt   # 课堂会话、时间线同步、题目倒计时与交卷调度
│   ├── ClassroomMonitorService.kt   # 前台保活服务与后台开课监听
│   └── NotificationHelper.kt        # 高优先级发题/点名/签到通知
└── ui/
    ├── MainViewModel.kt             # 主状态管理与前后台轮询
    ├── theme/Theme.kt               # 主题配色
    └── screens/
        ├── LiveLessonScreen.kt      # 「课堂」首页
        ├── ProblemAnsweringScreen.kt# 「答题」独立页
        ├── CourseListScreen.kt      # 「课程」分页搜索页
        ├── CheckInScreen.kt         # 「签到」中心
        ├── ClassroomScreen.kt       # 课件浏览与课堂时间线
        └── SettingsScreen.kt        # 「设置」与账号/AI 配置
```

---

## 本地编译 APK

### 环境要求
- JDK 21
- Android SDK Platform 34 (`compileSdk = 34`, `minSdk = 24`)
- Gradle 8.7（已内置 Wrapper 配置）

### Windows 一键编译
在仓库根目录运行：

```powershell
powershell -ExecutionPolicy Bypass -File .\build_apk.ps1
```

或直接双击运行 `build_apk.bat`。构建完成后 APK 输出在：

```text
dist/ChangjiangYuketangHelper.apk
```

---

## 隐私与安全声明

- 本项目为纯本地 Android 客户端，**无任何第三方中继服务器**。
- 所有的雨课堂 Cookie、登录态、答题草稿以及用户自行填写的 AI API Key 均仅保存在本地设备 `SharedPreferences` 中，网络请求直连雨课堂官方接口及用户指定的 AI Endpoint。
- 本项目仅供技术学习与个人课堂辅助使用，请遵守所在学校及教学平台的相关规定。
