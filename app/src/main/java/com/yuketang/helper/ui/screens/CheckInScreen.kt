package com.yuketang.helper.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuketang.helper.data.OnLessonItem
import com.yuketang.helper.ui.MainUiState
import com.yuketang.helper.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun CheckInScreen(
    ui: MainUiState,
    onRefresh: () -> Unit,
    onCheckInLesson: (OnLessonItem) -> Unit,
    onOpenQrScanner: () -> Unit,
    onSubmitQrUrl: (String) -> Unit,
    onDirectLessonCheckIn: (String) -> Unit,
    onToggleBatchAccounts: (Boolean) -> Unit
) {
    var qrUrlInput by remember { mutableStateOf("") }
    var lessonIdInput by remember { mutableStateOf("") }
    val dateFormat = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(YktBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "签到中心",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = YktTextPrimary
            )
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "正在上课 · 一键签到 (${ui.onLessons.size})",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        IconButton(onClick = onRefresh, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新正在上课", tint = YktBlue)
                        }
                    }

                    if (ui.onLessons.isEmpty()) {
                        Text(
                            text = if (ui.activeAccount == null) "请先在「设置」中登录账号" else "当前暂无正在进行的课程，老师开课后点击右上角刷新即可一键签到",
                            fontSize = 12.sp,
                            color = YktTextSecondary
                        )
                    } else {
                        ui.onLessons.forEach { lesson ->
                            Surface(
                                color = YktBg,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = YktGreen)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = lesson.courseName,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp,
                                            color = YktTextPrimary
                                        )
                                        Text(
                                            text = lesson.title.ifBlank { "Lesson ID: ${lesson.lessonId}" },
                                            fontSize = 11.sp,
                                            color = YktTextSecondary
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Button(
                                        onClick = { onCheckInLesson(lesson) },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text("立即签到", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("动态二维码签到（备用 / 旁听）", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "已选课课堂可在「课堂」页直接免扫码一键进班；仅旁听或服务端强制校验时才需扫描教室大屏动态二维码。",
                        fontSize = 12.sp,
                        color = YktTextSecondary
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = onOpenQrScanner,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("打开相机扫描动态二维码")
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = qrUrlInput,
                        onValueChange = { qrUrlInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("或粘贴二维码链接 / 参数") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            if (qrUrlInput.isNotBlank()) onSubmitQrUrl(qrUrlInput.trim())
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("解析链接并签到")
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("直接签到 (Lesson ID)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = lessonIdInput,
                        onValueChange = { lessonIdInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("输入课堂 Lesson ID") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("全部已登录账号同步签到", fontSize = 13.sp, color = YktTextPrimary)
                        Switch(
                            checked = ui.batchAllAccounts,
                            onCheckedChange = onToggleBatchAccounts
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = {
                            if (lessonIdInput.isNotBlank()) onDirectLessonCheckIn(lessonIdInput.trim())
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Login, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("立即直接签到")
                    }
                }
            }
        }

        item {
            Text(
                text = "最近签到记录 (${ui.checkInRecords.size})",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = YktTextPrimary
            )
        }

        items(ui.checkInRecords, key = { it.id }) { rec ->
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(rec.courseName, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        Text(
                            "${rec.method} · ${dateFormat.format(Date(rec.timestamp))}",
                            fontSize = 11.sp,
                            color = YktTextSecondary
                        )
                    }
                    Surface(
                        color = if (rec.status == "成功") YktGreen.copy(alpha = 0.15f) else YktOrange.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = rec.status,
                            color = if (rec.status == "成功") YktGreen else YktOrange,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}
