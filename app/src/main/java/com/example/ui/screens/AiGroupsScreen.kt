package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.db.AnalysisStatus
import com.example.data.db.AnalysisTaskEntity
import com.example.data.db.PhotoGroupEntity
import com.example.data.db.PhotoWithDetails
import com.example.data.db.ProjectEntity
import com.example.data.db.SceneType
import com.example.settings.AppSettings
import com.example.ui.ImportProgressState
import com.example.ui.ReviewDisplayMode
import com.example.ui.components.AnalysisProgressBanner
import com.example.ui.components.PhotoThumbnailView
import com.example.ui.theme.AmberGold
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StatusApproved
import com.example.ui.theme.StatusBestPick
import com.example.ui.theme.StatusInfo

@Composable
fun AiGroupsScreen(
    project: ProjectEntity?,
    groups: List<PhotoGroupEntity>,
    photos: List<PhotoWithDetails>,
    settings: AppSettings,
    activeTask: AnalysisTaskEntity?,
    importProgress: ImportProgressState,
    onImportPhotos: () -> Unit,
    onRerunGrouping: () -> Unit,
    onPauseTask: (Long) -> Unit,
    onResumeTask: (Long) -> Unit,
    onReviewGroup: (Long, ReviewDisplayMode) -> Unit,
    onCreateManualGroup: (String, List<Long>) -> Unit,
    onMergeGroups: (Long, Long) -> Unit,
    onSplitGroup: (Long, List<Long>) -> Unit,
    onMovePhotoToGroup: (Long, Long) -> Unit,
    onRemovePhotoFromGroup: (Long) -> Unit
) {
    var expandedGroupId by remember { mutableStateOf<Long?>(null) }
    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var mergeSourceGroup by remember { mutableStateOf<PhotoGroupEntity?>(null) }
    var splitTargetGroup by remember { mutableStateOf<PhotoGroupEntity?>(null) }
    var movingPhoto by remember { mutableStateOf<PhotoWithDetails?>(null) }

    val photosByGroup = remember(photos) { photos.groupBy { it.photo.groupId } }
    val photoById = remember(photos) { photos.associateBy { it.photo.id } }

    Column(modifier = Modifier.fillMaxSize()) {
        // Header Bar
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("AI 相似照片分組", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            text = project?.name ?: "請先建立或選擇專案",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmberGold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row {
                        IconButton(onClick = onImportPhotos, modifier = Modifier.testTag("groups_import_button")) {
                            Icon(Icons.Filled.AddPhotoAlternate, contentDescription = "匯入照片", tint = AmberGold)
                        }
                        IconButton(onClick = { showCreateGroupDialog = true }, modifier = Modifier.testTag("groups_create_manual_button")) {
                            Icon(Icons.Filled.CreateNewFolder, contentDescription = "手動建立群組", tint = MaterialTheme.colorScheme.onSurface)
                        }
                        IconButton(onClick = onRerunGrouping, modifier = Modifier.testTag("groups_rerun_button")) {
                            Icon(Icons.Filled.Refresh, contentDescription = "重新自動分組", tint = StatusInfo)
                        }
                    }
                }

                // Active Weight Summary Chip
                val w = settings.weights.normalized()
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "權重：時間 ${(w.timeWeight * 100).toInt()}% · 場景 ${(w.sceneWeight * 100).toInt()}% · 人物 ${(w.personWeight * 100).toInt()}% · 畫面 ${(w.visualWeight * 100).toInt()}%  |  門檻 ${(settings.similarityThreshold * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }

                if (importProgress.isImporting || activeTask != null) {
                    AnalysisProgressBanner(
                        task = activeTask,
                        importProgress = importProgress,
                        onPause = { project?.let { onPauseTask(it.id) } },
                        onResume = { project?.let { onResumeTask(it.id) } }
                    )
                }
            }
        }

        if (project == null || photos.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(32.dp)
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = AmberGold.copy(alpha = 0.7f), modifier = Modifier.size(48.dp))
                    Text("尚未有可分析的照片", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "匯入 JPG、PNG、WebP、DNG 或 RAW 後，本機 AI 將自動結合拍攝時間、場景、人物與畫面內容進行分組並推薦最佳照片。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onImportPhotos,
                        colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = Color(0xFF1A1100)),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("匯入照片並分析")
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(groups, key = { it.id }) { group ->
                    val members = photosByGroup[group.id].orEmpty()
                    if (members.isEmpty() && group.isUnassigned) return@items

                    val repPhoto = group.representativePhotoId?.let { photoById[it] } ?: members.firstOrNull()
                    val bestPhoto = group.bestPhotoId?.let { photoById[it] }
                    val isExpanded = expandedGroupId == group.id
                    val sceneLabel = runCatching { SceneType.valueOf(group.sceneHint).labelZh }.getOrDefault("一般場景")

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(
                            1.dp,
                            if (group.isUnassigned) MaterialTheme.colorScheme.outlineVariant else AmberGold.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("group_card_${group.id}")
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.clickable {
                                    expandedGroupId = if (isExpanded) null else group.id
                                }
                            ) {
                                PhotoThumbnailView(
                                    thumbnailPath = repPhoto?.photo?.thumbnailPath,
                                    fallbackUri = repPhoto?.photo?.sourceUri,
                                    contentDescription = group.label,
                                    isDecodeError = repPhoto?.photo?.analysisStatus == AnalysisStatus.DECODE_ERROR.name,
                                    formatBadge = repPhoto?.photo?.format,
                                    modifier = Modifier.size(72.dp).clip(RoundedCornerShape(8.dp))
                                )

                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = if (group.isUnassigned) "待分類區" else group.label.ifBlank { "第 ${group.groupNumber} 組" },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                text = "${members.size} 張",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = AmberGold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }

                                    if (!group.isUnassigned) {
                                        Text(
                                            text = "場景：$sceneLabel · 相似度 ${(group.avgSimilarity * 100).toInt()}%",
                                            style = MonoMetricStyle,
                                            color = StatusInfo
                                        )
                                    } else {
                                        Text(
                                            text = "無法判定群組或待分析照片",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    bestPhoto?.let { bp ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Filled.Star, contentDescription = null, tint = StatusBestPick, modifier = Modifier.size(13.dp))
                                            Text(
                                                text = "最佳推薦：${bp.photo.fileName} (${bp.photo.overallQualityScore.toInt()}分)",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = StatusBestPick,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                Icon(
                                    imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = if (isExpanded) "收合" else "展開"
                                )
                            }

                            // Action Row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = { onReviewGroup(group.id, ReviewDisplayMode.SINGLE) },
                                    colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = Color(0xFF1A1100)),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.height(38.dp)
                                ) {
                                    Text("審核此組", style = MaterialTheme.typography.labelLarge)
                                }
                                if (members.size >= 2) {
                                    OutlinedButton(
                                        onClick = { onReviewGroup(group.id, ReviewDisplayMode.COMPARE_2) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier.height(38.dp)
                                    ) {
                                        Icon(Icons.Filled.Compare, contentDescription = null, modifier = Modifier.size(15.dp), tint = StatusInfo)
                                        Spacer(Modifier.width(4.dp))
                                        Text("比較", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                if (!group.isUnassigned && groups.count { !it.isUnassigned } >= 2) {
                                    IconButton(onClick = { mergeSourceGroup = group }) {
                                        Icon(Icons.Filled.MergeType, contentDescription = "合併群組", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                if (members.size >= 2) {
                                    IconButton(onClick = { splitTargetGroup = group }) {
                                        Icon(Icons.Filled.CallSplit, contentDescription = "拆分群組", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }

                            // Expanded member strip with manual move/remove actions
                            if (isExpanded) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(members, key = { it.photo.id }) { item ->
                                        Column(
                                            modifier = Modifier.width(88.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Box {
                                                PhotoThumbnailView(
                                                    thumbnailPath = item.photo.thumbnailPath,
                                                    fallbackUri = item.photo.sourceUri,
                                                    contentDescription = item.photo.fileName,
                                                    isDecodeError = item.photo.analysisStatus == AnalysisStatus.DECODE_ERROR.name,
                                                    formatBadge = item.photo.format,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .aspectRatio(1f)
                                                        .clip(RoundedCornerShape(6.dp))
                                                )
                                                if (item.photo.isRecommendedBest) {
                                                    Surface(
                                                        color = StatusBestPick,
                                                        shape = RoundedCornerShape(4.dp),
                                                        modifier = Modifier.align(Alignment.TopEnd).padding(3.dp)
                                                    ) {
                                                        Text("最佳", style = MaterialTheme.typography.labelSmall, color = Color.Black, modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp))
                                                    }
                                                }
                                            }
                                            Text(
                                                "${item.photo.overallQualityScore.toInt()}分",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (item.photo.overallQualityScore >= 75f) StatusApproved else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Row {
                                                IconButton(
                                                    onClick = { movingPhoto = item }
                                                ) {
                                                    Icon(Icons.Filled.DriveFileMove, contentDescription = "移動照片", modifier = Modifier.size(16.dp), tint = StatusInfo)
                                                }
                                                if (!group.isUnassigned) {
                                                    IconButton(
                                                        onClick = { onRemovePhotoFromGroup(item.photo.id) }
                                                    ) {
                                                        Icon(Icons.Filled.RemoveCircleOutline, contentDescription = "移出群組", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateGroupDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateGroupDialog = false },
            title = { Text("手動建立群組") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("群組名稱") },
                    placeholder = { Text("例如：頒獎典禮合照") },
                    singleLine = true
                )
            },
            dismissButton = { TextButton(onClick = { showCreateGroupDialog = false }) { Text("取消") } },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateManualGroup(name, emptyList())
                        showCreateGroupDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = Color(0xFF1A1100))
                ) { Text("建立") }
            }
        )
    }

    mergeSourceGroup?.let { src ->
        val targets = groups.filter { !it.isUnassigned && it.id != src.id }
        AlertDialog(
            onDismissRequest = { mergeSourceGroup = null },
            title = { Text("合併「${src.label}」至…") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    targets.forEach { tgt ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth().clickable {
                                onMergeGroups(src.id, tgt.id)
                                mergeSourceGroup = null
                            }
                        ) {
                            Text(
                                text = "${tgt.label}（${photosByGroup[tgt.id]?.size ?: 0} 張）",
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { mergeSourceGroup = null }) { Text("取消") } }
        )
    }

    splitTargetGroup?.let { grp ->
        val members = photosByGroup[grp.id].orEmpty()
        val pickedIds = remember { mutableStateListOf<Long>() }
        AlertDialog(
            onDismissRequest = { splitTargetGroup = null },
            title = { Text("從「${grp.label}」拆分照片") },
            text = {
                LazyColumn(modifier = Modifier.height(260.dp)) {
                    items(members, key = { it.photo.id }) { m ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable {
                                if (m.photo.id in pickedIds) pickedIds.remove(m.photo.id) else pickedIds.add(m.photo.id)
                            }.padding(vertical = 4.dp)
                        ) {
                            Checkbox(
                                checked = m.photo.id in pickedIds,
                                onCheckedChange = { c ->
                                    if (c) pickedIds.add(m.photo.id) else pickedIds.remove(m.photo.id)
                                }
                            )
                            Text(m.photo.fileName, style = MonoMetricStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { splitTargetGroup = null }) { Text("取消") } },
            confirmButton = {
                Button(
                    enabled = pickedIds.isNotEmpty(),
                    onClick = {
                        onSplitGroup(grp.id, pickedIds.toList())
                        splitTargetGroup = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = Color(0xFF1A1100))
                ) { Text("拆分成新組 (${pickedIds.size})") }
            }
        )
    }

    movingPhoto?.let { item ->
        val destinations = groups.filter { it.id != item.photo.groupId }
        AlertDialog(
            onDismissRequest = { movingPhoto = null },
            title = { Text("移動「${item.photo.fileName}」至") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    destinations.forEach { tgt ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth().clickable {
                                onMovePhotoToGroup(item.photo.id, tgt.id)
                                movingPhoto = null
                            }
                        ) {
                            Text(
                                text = if (tgt.isUnassigned) "待分類區" else tgt.label,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { movingPhoto = null }) { Text("取消") } }
        )
    }
}
