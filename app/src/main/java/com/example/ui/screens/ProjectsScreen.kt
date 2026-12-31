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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.db.PhotoGroupEntity
import com.example.data.db.ProjectEntity
import com.example.data.db.ProjectStats
import com.example.data.repository.PhotoReviewRepository
import com.example.ui.components.PhotoThumbnailView
import com.example.ui.components.RenameProjectDialog
import com.example.ui.theme.AmberGold
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StatusApproved
import com.example.ui.theme.StatusFavorite
import com.example.ui.theme.StatusInfo
import com.example.ui.theme.StatusRejected

@Composable
fun ProjectsScreen(
    projects: List<ProjectEntity>,
    selectedProjectId: Long?,
    repository: PhotoReviewRepository,
    onCreateProject: () -> Unit,
    onOpenProject: (Long) -> Unit,
    onImportToProject: (Long) -> Unit,
    onRenameProject: (Long, String) -> Unit,
    onDeleteProject: (Long) -> Unit,
    onExportCsv: (Long) -> Unit
) {
    var renamingTarget by remember { mutableStateOf<ProjectEntity?>(null) }
    var deletingTarget by remember { mutableStateOf<ProjectEntity?>(null) }
    var statsTarget by remember { mutableStateOf<ProjectEntity?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            FloatingActionButton(
                onClick = onCreateProject,
                containerColor = AmberGold,
                contentColor = Color(0xFF1A1100),
                modifier = Modifier.testTag("projects_fab_create")
            ) {
                Icon(Icons.Filled.Add, contentDescription = "建立新專案")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                Text("拍攝專案", style = MaterialTheme.typography.headlineMedium)
                Text(
                    text = "共 ${projects.size} 個專案 · 每個專案獨立保存照片索引與審核紀錄",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (projects.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(32.dp)
                    ) {
                        Icon(Icons.Filled.Folder, contentDescription = null, tint = AmberGold.copy(alpha = 0.7f), modifier = Modifier.size(48.dp))
                        Text("尚無專案", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "點擊右下角「＋」建立第一個拍攝專案。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(projects, key = { it.id }) { proj ->
                        val stats by repository.observeProjectStats(proj.id)
                            .collectAsStateWithLifecycle(initialValue = ProjectStats(proj.id))
                        ProjectItemCard(
                            project = proj,
                            stats = stats,
                            isSelected = proj.id == selectedProjectId,
                            onOpen = { onOpenProject(proj.id) },
                            onImport = { onImportToProject(proj.id) },
                            onStats = { statsTarget = proj },
                            onExport = { onExportCsv(proj.id) },
                            onRename = { renamingTarget = proj },
                            onDelete = { deletingTarget = proj }
                        )
                    }
                }
            }
        }
    }

    renamingTarget?.let { target ->
        RenameProjectDialog(
            currentName = target.name,
            onDismiss = { renamingTarget = null },
            onConfirm = { newName ->
                onRenameProject(target.id, newName)
                renamingTarget = null
            }
        )
    }

    deletingTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingTarget = null },
            title = { Text("刪除專案「${target.name}」？") },
            text = {
                Text("此動作將移除專案索引與審核紀錄，但不會刪除您手機內的原始照片檔案。")
            },
            dismissButton = { TextButton(onClick = { deletingTarget = null }) { Text("取消") } },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteProject(target.id)
                        deletingTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusRejected)
                ) { Text("確認刪除") }
            }
        )
    }

    statsTarget?.let { target ->
        val stats by repository.observeProjectStats(target.id)
            .collectAsStateWithLifecycle(initialValue = ProjectStats(target.id))
        val groups by repository.observeGroupsForProject(target.id)
            .collectAsStateWithLifecycle(initialValue = emptyList())
        ProjectStatsSheet(
            project = target,
            stats = stats,
            groups = groups,
            onExportCsv = {
                statsTarget = null
                onExportCsv(target.id)
            },
            onDismiss = { statsTarget = null }
        )
    }
}

@Composable
private fun ProjectItemCard(
    project: ProjectEntity,
    stats: ProjectStats,
    isSelected: Boolean,
    onOpen: () -> Unit,
    onImport: () -> Unit,
    onStats: () -> Unit,
    onExport: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) AmberGold else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .testTag("project_card_${project.id}")
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!project.coverThumbPath.isNullOrBlank()) {
                    PhotoThumbnailView(
                        thumbnailPath = project.coverThumbPath,
                        contentDescription = project.name,
                        modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Folder, contentDescription = null, tint = AmberGold, modifier = Modifier.size(28.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(project.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = "${stats.totalPhotos} 張 · ${stats.groupCount} 群組 · 通過 ${stats.approvedPhotos}",
                        style = MonoMetricStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (project.description.isNotBlank()) {
                        Text(project.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // Analysis & Review Progress Bars
            ProgressMiniRow("AI 分析", stats.analysisProgress, "${stats.analyzedPhotos}/${stats.totalPhotos}", StatusInfo)
            ProgressMiniRow("審核進度", stats.reviewProgress, "${stats.reviewedPhotos}/${stats.totalPhotos}", AmberGold)

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onImport,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(38.dp)
                ) {
                    Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp), tint = AmberGold)
                    Spacer(Modifier.width(4.dp))
                    Text("匯入", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelLarge)
                }
                Row {
                    IconButton(onClick = onStats) {
                        Icon(Icons.Filled.BarChart, contentDescription = "統計", tint = StatusInfo)
                    }
                    IconButton(onClick = onExport) {
                        Icon(Icons.Filled.FileDownload, contentDescription = "匯出 CSV", tint = StatusApproved)
                    }
                    IconButton(onClick = onRename) {
                        Icon(Icons.Filled.Edit, contentDescription = "重新命名", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Filled.Delete, contentDescription = "刪除專案", tint = StatusRejected)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgressMiniRow(label: String, progress: Float, countText: String, color: Color) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(56.dp))
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)),
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
        )
        Text(countText, style = MaterialTheme.typography.labelSmall, color = color, modifier = Modifier.width(52.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProjectStatsSheet(
    project: ProjectEntity,
    stats: ProjectStats,
    groups: List<PhotoGroupEntity>,
    onExportCsv: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("專案審核統計 · ${project.name}", style = MaterialTheme.typography.titleLarge)

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCell("總照片", "${stats.totalPhotos}", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                StatCell("已審核", "${stats.reviewedPhotos}", StatusInfo, Modifier.weight(1f))
                StatCell("待審核", "${stats.pendingReviewPhotos}", AmberGold, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCell("通過", "${stats.approvedPhotos}", StatusApproved, Modifier.weight(1f))
                StatCell("不通過", "${stats.rejectedPhotos}", StatusRejected, Modifier.weight(1f))
                StatCell("收藏", "${stats.favoritePhotos}", StatusFavorite, Modifier.weight(1f))
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("審核通過率（通過 / 已審核）", style = MaterialTheme.typography.bodyMedium)
                    Text("${"%.1f".format(stats.approvalRate * 100)}%", style = MaterialTheme.typography.titleLarge, color = StatusApproved)
                }
            }

            Text("相似群組數量：${stats.groupCount} 組 · 待分類區：${stats.unassignedCount} 張", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (stats.errorPhotos > 0) {
                Text("解碼失敗檔案：${stats.errorPhotos} 張", style = MaterialTheme.typography.bodySmall, color = StatusRejected)
            }

            Button(
                onClick = onExportCsv,
                colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = Color(0xFF1A1100)),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Icon(Icons.Filled.FileDownload, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("匯出 CSV 審核報告")
            }
        }
    }
}

@Composable
private fun StatCell(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleLarge, color = color)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
