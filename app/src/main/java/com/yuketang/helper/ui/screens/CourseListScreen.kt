package com.yuketang.helper.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yuketang.helper.data.CourseItem
import com.yuketang.helper.ui.MainUiState
import com.yuketang.helper.ui.theme.*

@Composable
fun CourseListScreen(
    ui: MainUiState,
    onSearchChange: (String) -> Unit,
    onPageChange: (Int) -> Unit,
    onCheckInCourse: (CourseItem) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(YktBg)
    ) {
        Surface(color = Color.White, shadowElevation = 2.dp) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "我的课程 (${ui.filteredCourses.size})",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = YktTextPrimary
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = ui.courseSearchQuery,
                    onValueChange = onSearchChange,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("搜索课程名称、教师或班级...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
                if (ui.sessionExpired) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "登录已失效，课程无法获取。请到「设置」重新登录。",
                        color = YktOrange,
                        fontSize = 12.sp
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(ui.pagedCourses, key = { "${it.courseId}_${it.classroomId}" }) { course ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = course.cover.ifBlank { "https://changjiang.yuketang.cn/static/images/course_default.png" },
                            contentDescription = course.name,
                            modifier = Modifier
                                .size(76.dp, 54.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(YktBlueLight),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = course.name,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (course.isOnLesson) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(
                                        color = YktGreen.copy(alpha = 0.15f),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = "上课中",
                                            color = YktGreen,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = listOf(course.teacherName, course.className)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" · ")
                                    .ifBlank { "课程ID: ${course.courseId}" },
                                fontSize = 12.sp,
                                color = YktTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (course.isOnLesson && !course.lessonId.isNullOrBlank()) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = { onCheckInCourse(course) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("进班", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // Paginated footer bar
        Surface(color = Color.White, shadowElevation = 4.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { onPageChange(ui.coursePage - 1) },
                    enabled = ui.coursePage > 1,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = "上一页")
                    Text("上一页")
                }
                Text(
                    text = "第 ${ui.coursePage} / ${ui.totalCoursePages} 页",
                    fontWeight = FontWeight.Medium,
                    color = YktTextPrimary
                )
                OutlinedButton(
                    onClick = { onPageChange(ui.coursePage + 1) },
                    enabled = ui.coursePage < ui.totalCoursePages,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("下一页")
                    Icon(Icons.Default.ChevronRight, contentDescription = "下一页")
                }
            }
        }
    }
}
