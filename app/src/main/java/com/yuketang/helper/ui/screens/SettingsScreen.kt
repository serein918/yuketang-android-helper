package com.yuketang.helper.ui.screens

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yuketang.helper.data.AiApiConfig
import com.yuketang.helper.data.AiProviderPreset
import com.yuketang.helper.data.YktServer
import com.yuketang.helper.ui.MainUiState
import com.yuketang.helper.ui.theme.*
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    ui: MainUiState,
    onSelectServer: (YktServer) -> Unit,
    onOpenLoginDialog: () -> Unit,
    onCloseLoginDialog: () -> Unit,
    onStartWeChatLogin: () -> Unit,
    onStartAppQrLogin: () -> Unit,
    onStartMpLogin: () -> Unit,
    onImportCookie: (String) -> Unit,
    onSwitchAccount: (String) -> Unit,
    onDeleteAccount: (String) -> Unit,
    onSaveAiConfig: (AiApiConfig) -> Unit,
    onTestAiConnection: (AiApiConfig) -> Unit,
    onToggleAutoMonitor: (Boolean) -> Unit,
    onToggleAutoCheckIn: (Boolean) -> Unit,
    onToggleAutoLocationCheckIn: (Boolean) -> Unit,
    onToggleNotifyProblem: (Boolean) -> Unit,
    onToggleAllowTimeoutRetry: (Boolean) -> Unit
) {
    var aiEnabled by remember(ui.aiConfig) { mutableStateOf(ui.aiConfig.enabled) }
    var aiProviderId by remember(ui.aiConfig) { mutableStateOf(ui.aiConfig.providerId) }
    var aiApiKey by remember(ui.aiConfig) { mutableStateOf(ui.aiConfig.apiKey) }
    var aiBaseUrl by remember(ui.aiConfig) { mutableStateOf(ui.aiConfig.baseUrl) }
    var aiModel by remember(ui.aiConfig) { mutableStateOf(ui.aiConfig.model) }
    var aiAutoAnswer by remember(ui.aiConfig) { mutableStateOf(ui.aiConfig.autoAnswerEnabled) }
    var aiDelay by remember(ui.aiConfig) { mutableStateOf(ui.aiConfig.submitDelaySec.toFloat()) }
    var showApiKey by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(YktBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("设置与账号", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = YktTextPrimary)
        }

        // Account Card
        item {
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("账号管理 (${ui.accounts.size})", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        FilledTonalButton(onClick = onOpenLoginDialog) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("添加账号")
                        }
                    }

                    if (ui.accounts.isEmpty()) {
                        Text("暂无已登录账号", color = YktTextSecondary, fontSize = 13.sp)
                    } else {
                        ui.accounts.forEach { acc ->
                            val isActive = acc.uid == ui.activeUid
                            Surface(
                                color = if (isActive) YktBlueLight else YktBg,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSwitchAccount(acc.uid) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = acc.name + if (isActive) " (当前)" else "",
                                            fontWeight = FontWeight.Bold,
                                            color = if (isActive) YktBlueDark else YktTextPrimary
                                        )
                                        Text(
                                            text = "UID: ${acc.uid} · ${acc.school.ifBlank { "雨课堂" }}",
                                            fontSize = 12.sp,
                                            color = YktTextSecondary
                                        )
                                    }
                                    IconButton(onClick = { onDeleteAccount(acc.uid) }) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "删除", tint = YktRed)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Server Selector
        item {
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("雨课堂服务器", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        YktServer.entries.take(2).forEach { srv ->
                            FilterChip(
                                selected = ui.selectedServer == srv,
                                onClick = { onSelectServer(srv) },
                                label = { Text(srv.label, fontSize = 12.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        YktServer.entries.drop(2).forEach { srv ->
                            FilterChip(
                                selected = ui.selectedServer == srv,
                                onClick = { onSelectServer(srv) },
                                label = { Text(srv.label, fontSize = 12.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // AI API Config (Optional & Provider-Agnostic)
        item {
            val selectedPreset = AiProviderPreset.fromId(aiProviderId)
            val currentConfig = ui.aiConfig.copy(
                enabled = aiEnabled,
                providerId = aiProviderId,
                apiKey = aiApiKey.trim(),
                baseUrl = aiBaseUrl.trim(),
                model = aiModel.trim(),
                autoAnswerEnabled = aiAutoAnswer,
                submitDelaySec = aiDelay.roundToInt()
            )

            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("AI 自动答题配置（可选）", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(
                                text = "支持 OpenAI / DeepSeek / 通义千问 / 智谱 / Kimi / Gemini 及自定义兼容接口",
                                fontSize = 11.sp,
                                color = YktTextSecondary
                            )
                        }
                        Switch(
                            checked = aiEnabled,
                            onCheckedChange = { enabled ->
                                aiEnabled = enabled
                                onSaveAiConfig(currentConfig.copy(enabled = enabled))
                            }
                        )
                    }

                    if (aiEnabled) {
                        Text("服务商预设", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = YktTextSecondary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(AiProviderPreset.entries) { preset ->
                                FilterChip(
                                    selected = aiProviderId == preset.id,
                                    onClick = {
                                        aiProviderId = preset.id
                                        if (preset.defaultBaseUrl.isNotBlank()) {
                                            aiBaseUrl = preset.defaultBaseUrl
                                        }
                                        preset.suggestedModels.firstOrNull()?.let { aiModel = it }
                                    },
                                    label = { Text(preset.label, fontSize = 12.sp) }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = aiApiKey,
                            onValueChange = { aiApiKey = it },
                            label = { Text("API Key") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showApiKey = !showApiKey }) {
                                    Icon(
                                        if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = null
                                    )
                                }
                            }
                        )

                        OutlinedTextField(
                            value = aiBaseUrl,
                            onValueChange = { aiBaseUrl = it },
                            label = { Text("API Endpoint / Base URL") },
                            placeholder = { Text("https://api.openai.com/v1/chat/completions") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )

                        OutlinedTextField(
                            value = aiModel,
                            onValueChange = { aiModel = it },
                            label = { Text("模型名称 (Model，可自由输入)") },
                            placeholder = { Text("例如 gpt-4o-mini / qwen-plus / deepseek-chat") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )

                        if (selectedPreset.suggestedModels.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(selectedPreset.suggestedModels) { m ->
                                    FilterChip(
                                        selected = aiModel == m,
                                        onClick = { aiModel = m },
                                        label = { Text(m, fontSize = 12.sp) }
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("收到习题时自动解析并提交", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                Text("关闭时仅在答题页手动点击「AI 解析」才会调用", fontSize = 11.sp, color = YktTextSecondary)
                            }
                            Switch(checked = aiAutoAnswer, onCheckedChange = { aiAutoAnswer = it })
                        }

                        if (aiAutoAnswer) {
                            Text("自动提交延迟：${aiDelay.roundToInt()} 秒", fontSize = 13.sp)
                            Slider(
                                value = aiDelay,
                                onValueChange = { aiDelay = it },
                                valueRange = 0f..30f,
                                steps = 29
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { onTestAiConnection(currentConfig) },
                                enabled = !ui.isTestingAi,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (ui.isTestingAi) "测试中..." else "测试连接")
                            }
                            Button(
                                onClick = { onSaveAiConfig(currentConfig) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("保存配置")
                            }
                        }

                        if (!ui.aiTestResult.isNullOrBlank()) {
                            Text(
                                text = ui.aiTestResult,
                                fontSize = 12.sp,
                                color = if (ui.aiTestResult.startsWith("连接成功")) YktGreen else YktRed
                            )
                        }
                    } else {
                        Text(
                            text = "已关闭 AI 自动答题：上课时可在「答题」独立页手动选择或输入答案提交。",
                            fontSize = 12.sp,
                            color = YktTextSecondary
                        )
                    }
                }
            }
        }

        // Automation & Notification Switches
        item {
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("课堂、补交与通知", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    SettingSwitchRow("支持超时自动补交 (Retry)", ui.allowTimeoutRetry, onToggleAllowTimeoutRetry)
                    SettingSwitchRow("后台保活监听服务", ui.autoMonitorEnabled, onToggleAutoMonitor)
                    SettingSwitchRow("检测到开课免扫码自动进班", ui.autoCheckInOnLesson, onToggleAutoCheckIn)
                    SettingSwitchRow("收到位置签到请求自动签到", ui.autoLocationCheckIn, onToggleAutoLocationCheckIn)
                    SettingSwitchRow("老师发布随堂习题弹窗/响铃通知", ui.notifyOnProblem, onToggleNotifyProblem)
                }
            }
        }
    }

    if (ui.showLoginDialog) {
        LoginModalDialog(
            ui = ui,
            onDismiss = onCloseLoginDialog,
            onStartWeChat = onStartWeChatLogin,
            onStartAppQr = onStartAppQrLogin,
            onStartMp = onStartMpLogin,
            onImportCookie = onImportCookie
        )
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun LoginModalDialog(
    ui: MainUiState,
    onDismiss: () -> Unit,
    onStartWeChat: () -> Unit,
    onStartAppQr: () -> Unit,
    onStartMp: () -> Unit,
    onImportCookie: (String) -> Unit
) {
    var tabIndex by remember { mutableIntStateOf(0) }
    var cookieInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("登录${ui.selectedServer.label}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TabRow(selectedTabIndex = tabIndex) {
                    Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("公众号码", fontSize = 12.sp) })
                    Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("微信扫码", fontSize = 12.sp) })
                    Tab(selected = tabIndex == 2, onClick = { tabIndex = 2 }, text = { Text("APP扫码", fontSize = 12.sp) })
                    Tab(selected = tabIndex == 3, onClick = { tabIndex = 3 }, text = { Text("Cookie", fontSize = 12.sp) })
                }

                when (tabIndex) {
                    0 -> {
                        LaunchedEffect(Unit) {
                            if (ui.mpQrInfo == null) onStartMp()
                        }
                        val context = LocalContext.current
                        val bitmap = remember(ui.mpQrImage) {
                            ui.mpQrImage?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (bitmap != null) {
                                Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = "雨课堂公众号登录二维码",
                                    modifier = Modifier.size(200.dp)
                                )
                            } else {
                                CircularProgressIndicator(modifier = Modifier.padding(24.dp))
                            }
                            Text(ui.loginStatusText, fontSize = 12.sp, color = YktTextSecondary)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(
                                    enabled = ui.mpQrImage != null,
                                    onClick = {
                                        val ok = ui.mpQrImage?.let { saveImageToGallery(context, it) } ?: false
                                        Toast.makeText(
                                            context,
                                            if (ok) "已保存到相册，打开微信「扫一扫」→ 右上角相册 选择该图片" else "保存失败，请截图后在微信中识别",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                ) { Text("保存到相册") }
                                TextButton(onClick = { openWeChat(context) }) { Text("打开微信") }
                                TextButton(onClick = onStartMp) { Text("刷新") }
                            }
                            Text(
                                "此码为雨课堂公众号二维码，本机登录可：保存到相册 → 微信扫一扫 → 相册识别；或截图发到「文件传输助手」后长按识别。",
                                fontSize = 11.sp,
                                color = YktTextSecondary
                            )
                        }
                    }
                    1 -> {
                        LaunchedEffect(Unit) {
                            if (ui.weChatQrInfo == null) onStartWeChat()
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (ui.weChatQrInfo != null) {
                                AsyncImage(
                                    model = ui.weChatQrInfo.qrImageUrl,
                                    contentDescription = "微信登录二维码",
                                    modifier = Modifier.size(180.dp)
                                )
                            } else {
                                CircularProgressIndicator(modifier = Modifier.padding(24.dp))
                            }
                            Text(ui.loginStatusText, fontSize = 12.sp, color = YktTextSecondary)
                            Text(
                                "注意：微信网站登录码受微信限制，不支持相册/长按识别，只能用另一台设备的微信摄像头扫。",
                                fontSize = 11.sp,
                                color = YktOrange
                            )
                            TextButton(onClick = onStartWeChat) { Text("刷新二维码") }
                        }
                    }
                    2 -> {
                        LaunchedEffect(Unit) {
                            if (ui.appQrInfo == null) onStartAppQr()
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (ui.appQrInfo != null && ui.appQrInfo.qrImage.isNotBlank()) {
                                AsyncImage(
                                    model = ui.appQrInfo.qrImage,
                                    contentDescription = "雨课堂二维码",
                                    modifier = Modifier.size(180.dp)
                                )
                            } else {
                                CircularProgressIndicator(modifier = Modifier.padding(24.dp))
                            }
                            Text(ui.loginStatusText, fontSize = 12.sp, color = YktTextSecondary)
                            TextButton(onClick = onStartAppQr) { Text("刷新二维码") }
                        }
                    }
                    3 -> {
                        Text(
                            "粘贴浏览器或抓包得到的 sessionid 或完整 Cookie 字符串：",
                            fontSize = 12.sp,
                            color = YktTextSecondary
                        )
                        OutlinedTextField(
                            value = cookieInput,
                            onValueChange = { cookieInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("sessionid=xxxx; ...") },
                            maxLines = 4
                        )
                        if (ui.loginStatusText.isNotBlank()) {
                            Text(ui.loginStatusText, fontSize = 12.sp, color = YktOrange)
                        }
                        Button(
                            onClick = { onImportCookie(cookieInput.trim()) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("导入并验证")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

/** 保存二维码到系统相册（Android 10+ 无需存储权限） */
private fun saveImageToGallery(context: Context, bytes: ByteArray): Boolean {
    return try {
        val name = "yuketang_login_${System.currentTimeMillis()}.jpg"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/YuketangHelper")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } else {
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return false
            @Suppress("DEPRECATION")
            MediaStore.Images.Media.insertImage(context.contentResolver, bitmap, name, "雨课堂登录二维码") != null
        }
    } catch (_: Exception) {
        false
    }
}

private fun openWeChat(context: Context) {
    val intent = context.packageManager.getLaunchIntentForPackage("com.tencent.mm")
    if (intent != null) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } else {
        Toast.makeText(context, "未检测到微信", Toast.LENGTH_SHORT).show()
    }
}
