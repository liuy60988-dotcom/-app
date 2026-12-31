package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.db.AnalysisStatus
import com.example.data.db.AnalysisTaskEntity
import com.example.data.db.PhotoEntity
import com.example.data.db.ReviewStatus
import com.example.data.db.SceneType
import com.example.data.db.TaskState
import com.example.ui.ImportProgressState
import com.example.ui.theme.AmberGold
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StatusApproved
import com.example.ui.theme.StatusApprovedContainer
import com.example.ui.theme.StatusFavorite
import com.example.ui.theme.StatusInfo
import com.example.ui.theme.StatusRejected
import com.example.ui.theme.StatusRejectedContainer
import java.io.File
import java.text.DecimalFormat

@Composable
fun PhotoThumbnailView(
    thumbnailPath: String?,
    fallbackUri: String? = null,
    contentDescription: String,
    isDecodeError: Boolean = false,
    formatBadge: String? = null,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val context = LocalContext.current
    val model = remember(thumbnailPath, fallbackUri) {
        when {
            !thumbnailPath.isNullOrBlank() && File(thumbnailPath).exists() -> File(thumbnailPath)
            !fallbackUri.isNullOrBlank() -> fallbackUri
            else -> null
        }
    }

    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        if (model == null || isDecodeError) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.BrokenImage,
                    contentDescription = contentDescription,
                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                    modifier = Modifier.size(22.dp)
                )
                if (isDecodeError) {
                    Text(
                        text = "解碼失敗",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        } else {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(model)
                    .crossfade(120)
                    .build(),
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (!formatBadge.isNullOrBlank() && (formatBadge.equals("DNG", true) || formatBadge.equals("RAW", true) || formatBadge.length >= 3 && formatBadge !in setOf("JPG", "JPEG"))) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
            ) {
                Text(
                    text = formatBadge.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberGold,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
        }
    }
}

@Composable
fun OfflineModePill(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = StatusApprovedContainer,
        border = BorderStroke(1.dp, StatusApproved.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Shield,
                contentDescription = null,
                tint = StatusApproved,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = "本機離線運算",
                style = MaterialTheme.typography.labelSmall,
                color = StatusApproved,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun StatusIndicatorBadge(status: ReviewStatus, modifier: Modifier = Modifier) {
    val (bg, fg, label, icon) = when (status) {
        ReviewStatus.APPROVED -> Quad(StatusApprovedContainer, StatusApproved, "通過", Icons.Filled.CheckCircle)
        ReviewStatus.REJECTED -> Quad(StatusRejectedContainer, StatusRejected, "不通過", Icons.Outlined.Cancel)
        ReviewStatus.PENDING -> Quad(
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
            "待審核",
            Icons.Outlined.Info
        )
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = bg,
        border = BorderStroke(0.5.dp, fg.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(12.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = fg)
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

@Composable
fun AnalysisProgressBanner(
    task: AnalysisTaskEntity?,
    importProgress: ImportProgressState,
    onPause: () -> Unit,
    onResume: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (importProgress.isImporting) {
        val progress = if (importProgress.total > 0) importProgress.current.toFloat() / importProgress.total else 0f
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.4f))
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "匯入照片中 (${importProgress.current}/${importProgress.total})",
                        style = MaterialTheme.typography.labelLarge,
                        color = AmberGold
                    )
                    Text(
                        text = "${(progress * 100).toInt()}%",
                        style = MonoMetricStyle,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = AmberGold,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                )
                if (importProgress.currentFileName.isNotBlank()) {
                    Text(
                        text = importProgress.currentFileName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        return
    }

    if (task == null) return
    val state = runCatching { TaskState.valueOf(task.state) }.getOrDefault(TaskState.IDLE)
    if (state == TaskState.IDLE || state == TaskState.COMPLETED) return

    val progress = if (task.totalCount > 0) task.processedCount.toFloat() / task.totalCount else 0f
    val accent = when (state) {
        TaskState.RUNNING -> StatusInfo
        TaskState.PAUSED -> AmberGold
        TaskState.FAILED -> StatusRejected
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                    Text(
                        text = "${state.labelZh} · ${task.processedCount}/${task.totalCount}",
                        style = MaterialTheme.typography.labelLarge,
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (state == TaskState.RUNNING) {
                    IconButton(
                        onClick = onPause,
                        modifier = Modifier.testTag("pause_analysis_button")
                    ) {
                        Icon(Icons.Filled.Pause, contentDescription = "暫停分析", tint = AmberGold)
                    }
                } else if (state == TaskState.PAUSED || state == TaskState.FAILED) {
                    IconButton(
                        onClick = onResume,
                        modifier = Modifier.testTag("resume_analysis_button")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "繼續分析", tint = StatusApproved)
                    }
                }
            }
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = accent,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            )
            Text(
                text = listOfNotNull(
                    task.message.takeIf { it.isNotBlank() },
                    "${task.activeResolutionPx}px".takeIf { task.activeResolutionPx > 0 },
                    task.thermalNote.takeIf { it.isNotBlank() }
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun CreateProjectDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, description: String, importImmediately: Boolean) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("建立新拍攝專案") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("專案名稱") },
                    placeholder = { Text("例如：2026 校園運動會決賽") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("project_name_input")
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("備註說明（選填）") },
                    placeholder = { Text("拍攝地點、器材或客戶") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onCreate(name.ifBlank { "未命名拍攝專案" }, desc, false) },
                    modifier = Modifier.testTag("create_project_confirm_button")
                ) {
                    Text("僅建立")
                }
                Button(
                    onClick = { onCreate(name.ifBlank { "未命名拍攝專案" }, desc, true) },
                    colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = Color(0xFF1A1100)),
                    modifier = Modifier.testTag("create_and_import_button")
                ) {
                    Text("建立並匯入")
                }
            }
        }
    )
}

@Composable
fun RenameProjectDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修改專案名稱") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("新名稱") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = {
            Button(
                onClick = { onConfirm(text.trim().ifBlank { currentName }) },
                colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = Color(0xFF1A1100))
            ) { Text("儲存") }
        }
    )
}

@Composable
fun ImportSourceDialog(
    onDismiss: () -> Unit,
    onPickFromGallery: () -> Unit,
    onPickFromFilesRaw: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("選擇照片匯入方式") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "本 App 不修改任何原始照片，採用系統零權限安全選取器。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onDismiss(); onPickFromGallery() }
                        .testTag("import_gallery_option")
                ) {
                    Row(
                        Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, tint = AmberGold)
                        Column {
                            Text("相簿快速選取", style = MaterialTheme.typography.titleSmall)
                            Text("支援 JPG、JPEG、PNG、WebP 多張批次選取", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onDismiss(); onPickFromFilesRaw() }
                        .testTag("import_files_raw_option")
                ) {
                    Row(
                        Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = StatusInfo)
                        Column {
                            Text("檔案 / RAW / DNG 匯入", style = MaterialTheme.typography.titleSmall)
                            Text("保留長期 URI 權限，支援 DNG 與裝置可解碼 RAW", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoExifAndAiSheet(
    photo: PhotoEntity,
    onDismiss: () -> Unit
) {
    val sizeText = remember(photo.fileSizeBytes) { formatBytes(photo.fileSizeBytes) }
    val resolutionText = if (photo.widthPx > 0 && photo.heightPx > 0) "${photo.widthPx} × ${photo.heightPx} px" else "未提供"
    val sceneLabel = runCatching { SceneType.valueOf(photo.sceneType).labelZh }.getOrDefault(photo.sceneType)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("EXIF 與本機 AI 分析詳情", style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "關閉")
                }
            }

            Text(
                text = photo.fileName,
                style = MonoMetricStyle,
                color = AmberGold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (photo.analysisStatus == AnalysisStatus.DECODE_ERROR.name && !photo.analysisError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = StatusRejectedContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "錯誤：${photo.analysisError}",
                        color = StatusRejected,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("EXIF 拍攝資訊", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ExifRow("相機品牌", photo.cameraMake ?: "未提供")
            ExifRow("相機型號", photo.cameraModel ?: "未提供")
            ExifRow("拍攝時間", photo.capturedAtDisplay ?: "未提供")
            ExifRow("快門速度", photo.shutterSpeed ?: "未提供")
            ExifRow("光圈值", photo.aperture ?: "未提供")
            ExifRow("ISO 感光度", photo.iso ?: "未提供")
            ExifRow("焦距", photo.focalLength ?: "未提供")
            ExifRow("解析度", resolutionText)
            ExifRow("格式 / 檔案大小", "${photo.format} · $sizeText")
            if (photo.isRawOrDng) {
                ExifRow("RAW 內嵌預覽", if (photo.hasEmbeddedPreview) "已偵測並優先使用" else "未偵測到")
            }

            if (photo.analysisStatus == AnalysisStatus.DONE.name) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text("AI 品質評分（總分 ${"%.1f".format(photo.overallQualityScore)}）", style = MaterialTheme.typography.titleSmall, color = AmberGold)
                ExifRow("AI 場景辨識", "$sceneLabel (${(photo.sceneConfidence * 100).toInt()}%)")
                ExifRow("偵測人物 / 臉部", "${photo.faceCount} 張臉（僅作匿名分組）")
                QualityMeterRow("清晰度", photo.sharpnessScore)
                QualityMeterRow("對焦程度", photo.focusScore)
                QualityMeterRow("抗手震程度", photo.motionBlurScore)
                QualityMeterRow("曝光狀況", photo.exposureScore)
                QualityMeterRow("人物完整度", photo.subjectCompletenessScore)
                QualityMeterRow("臉部清晰度", photo.faceSharpnessScore)
                QualityMeterRow("無遮擋程度", photo.occlusionScore)
                QualityMeterRow("構圖完整性", photo.compositionScore)
                if (photo.recommendationReason.isNotBlank()) {
                    Text(
                        text = "推薦依據：${photo.recommendationReason}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ExifRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MonoMetricStyle, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun QualityMeterRow(label: String, score: Float) {
    val barColor = when {
        score >= 78f -> StatusApproved
        score >= 58f -> AmberGold
        else -> StatusRejected
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(76.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LinearProgressIndicator(
            progress = { (score / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)),
            color = barColor,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
        )
        Text("${score.toInt()}", style = MonoMetricStyle, color = barColor, modifier = Modifier.width(28.dp))
    }
}

@Composable
fun MiniStarsAndFav(rating: Int, isFavorite: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        if (rating > 0) {
            Icon(Icons.Filled.Star, contentDescription = null, tint = AmberGold, modifier = Modifier.size(12.dp))
            Text("$rating", style = MaterialTheme.typography.labelSmall, color = AmberGold)
        }
        if (isFavorite) {
            Icon(Icons.Filled.Favorite, contentDescription = null, tint = StatusFavorite, modifier = Modifier.size(12.dp))
        }
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "未提供"
    val df = DecimalFormat("0.0")
    return when {
        bytes >= 1024L * 1024L * 1024L -> "${df.format(bytes / (1024.0 * 1024.0 * 1024.0))} GB"
        bytes >= 1024L * 1024L -> "${df.format(bytes / (1024.0 * 1024.0))} MB"
        bytes >= 1024L -> "${df.format(bytes / 1024.0)} KB"
        else -> "$bytes B"
    }
}
