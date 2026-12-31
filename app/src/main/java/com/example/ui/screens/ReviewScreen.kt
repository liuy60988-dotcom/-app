package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.db.AnalysisStatus
import com.example.data.db.IssueTag
import com.example.data.db.PhotoGroupEntity
import com.example.data.db.PhotoWithDetails
import com.example.data.db.ProjectEntity
import com.example.data.db.ReviewStatus
import com.example.ui.ReviewDisplayMode
import com.example.ui.components.PhotoExifAndAiSheet
import com.example.ui.components.PhotoThumbnailView
import com.example.ui.theme.AmberGold
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StatusApproved
import com.example.ui.theme.StatusBestPick
import com.example.ui.theme.StatusFavorite
import com.example.ui.theme.StatusInfo
import com.example.ui.theme.StatusRejected
import kotlinx.coroutines.launch

@Composable
fun ReviewScreen(
    project: ProjectEntity?,
    groups: List<PhotoGroupEntity>,
    allPhotos: List<PhotoWithDetails>,
    activeGroupFilterId: Long?,
    displayMode: ReviewDisplayMode,
    activePhotoIndex: Int,
    onBack: () -> Unit,
    onClearGroupFilter: () -> Unit,
    onChangeDisplayMode: (ReviewDisplayMode) -> Unit,
    onPhotoIndexChanged: (Int) -> Unit,
    onSetStatus: (Long, ReviewStatus) -> Unit,
    onBatchSetStatus: (List<Long>, ReviewStatus) -> Unit,
    onSetRating: (Long, Int) -> Unit,
    onToggleFavorite: (Long) -> Unit,
    onToggleIssueTag: (Long, IssueTag) -> Unit,
    onSaveNote: (Long, String) -> Unit
) {
    val filteredPhotos = remember(allPhotos, activeGroupFilterId) {
        if (activeGroupFilterId == null) allPhotos
        else allPhotos.filter { it.photo.groupId == activeGroupFilterId }
    }
    val activeGroupName = remember(groups, activeGroupFilterId) {
        activeGroupFilterId?.let { id -> groups.firstOrNull { it.id == id }?.label }
    }

    var isFullScreen by remember { mutableStateOf(false) }
    var showExifSheet by remember { mutableStateOf(false) }
    var showNoteDialog by remember { mutableStateOf(false) }

    // Handle Android Back button cleanly for sub-modes
    BackHandler(enabled = isFullScreen || displayMode != ReviewDisplayMode.SINGLE || activeGroupFilterId != null) {
        when {
            isFullScreen -> isFullScreen = false
            displayMode != ReviewDisplayMode.SINGLE -> onChangeDisplayMode(ReviewDisplayMode.SINGLE)
            activeGroupFilterId != null -> onClearGroupFilter()
        }
    }

    if (filteredPhotos.isEmpty()) {
        Column(Modifier.fillMaxSize()) {
            ReviewTopBar(
                projectName = project?.name ?: "審圖工作站",
                subtitle = activeGroupName ?: "尚無照片",
                displayMode = displayMode,
                onBack = onBack,
                onChangeDisplayMode = onChangeDisplayMode,
                onOpenExif = {},
                onToggleFullScreen = {},
                isFullScreen = false
            )
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("此專案或群組尚無照片可供審核", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }

    val safeIndex = activePhotoIndex.coerceIn(0, filteredPhotos.lastIndex)
    val currentPhotoItem = filteredPhotos[safeIndex]

    Column(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // Top Bar (hidden in fullscreen)
        if (!isFullScreen) {
            ReviewTopBar(
                projectName = activeGroupName?.let { "${project?.name ?: ""} · $it" } ?: (project?.name ?: "審圖"),
                subtitle = "${safeIndex + 1} / ${filteredPhotos.size}",
                displayMode = displayMode,
                onBack = {
                    if (activeGroupFilterId != null) onClearGroupFilter() else onBack()
                },
                onChangeDisplayMode = onChangeDisplayMode,
                onOpenExif = { showExifSheet = true },
                onToggleFullScreen = { isFullScreen = true },
                isFullScreen = false
            )
        }

        when (displayMode) {
            ReviewDisplayMode.GRID -> {
                ReviewGridMode(
                    photos = filteredPhotos,
                    onSelectPhoto = { idx ->
                        onPhotoIndexChanged(idx)
                        onChangeDisplayMode(ReviewDisplayMode.SINGLE)
                    },
                    onBatchStatus = onBatchSetStatus
                )
            }
            ReviewDisplayMode.COMPARE_2 -> {
                SynchronizedComparePane(
                    photos = filteredPhotos,
                    count = 2,
                    initialIndex = safeIndex,
                    onPickBest = { id -> onSetStatus(id, ReviewStatus.APPROVED) },
                    onReject = { id -> onSetStatus(id, ReviewStatus.REJECTED) }
                )
            }
            ReviewDisplayMode.COMPARE_4 -> {
                SynchronizedComparePane(
                    photos = filteredPhotos,
                    count = 4,
                    initialIndex = safeIndex,
                    onPickBest = { id -> onSetStatus(id, ReviewStatus.APPROVED) },
                    onReject = { id -> onSetStatus(id, ReviewStatus.REJECTED) }
                )
            }
            ReviewDisplayMode.SINGLE -> {
                val pagerState = rememberPagerState(initialPage = safeIndex, pageCount = { filteredPhotos.size })
                val scope = rememberCoroutineScope()
                val stripState = rememberLazyListState()

                LaunchedEffect(pagerState.currentPage) {
                    if (pagerState.currentPage != safeIndex) {
                        onPhotoIndexChanged(pagerState.currentPage)
                    }
                    stripState.animateScrollToItem(pagerState.currentPage)
                }

                // Zoom state resets whenever active photo changes
                var zoomScale by remember(currentPhotoItem.photo.id) { mutableFloatStateOf(1f) }
                var zoomOffset by remember(currentPhotoItem.photo.id) { mutableStateOf(Offset.Zero) }

                // Center Large Photo Viewport
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color.Black)
                ) {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = zoomScale <= 1.05f,
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        val item = filteredPhotos[page]
                        val transformState = rememberTransformableState { z, p, _ ->
                            if (page == pagerState.currentPage) {
                                val next = (zoomScale * z).coerceIn(1f, 5f)
                                zoomScale = next
                                zoomOffset = if (next > 1.02f) zoomOffset + p else Offset.Zero
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .transformable(state = transformState, enabled = zoomScale > 1.02f || page == pagerState.currentPage)
                                .pointerInput(item.photo.id) {
                                    detectTapGestures(onDoubleTap = {
                                        if (zoomScale > 1.5f) {
                                            zoomScale = 1f; zoomOffset = Offset.Zero
                                        } else {
                                            zoomScale = 2f
                                        }
                                    })
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            PhotoThumbnailView(
                                thumbnailPath = null, // Display original/URI quality in review viewport
                                fallbackUri = item.photo.sourceUri,
                                contentDescription = item.photo.fileName,
                                isDecodeError = item.photo.analysisStatus == AnalysisStatus.DECODE_ERROR.name,
                                formatBadge = item.photo.format,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer(
                                        scaleX = if (page == pagerState.currentPage) zoomScale else 1f,
                                        scaleY = if (page == pagerState.currentPage) zoomScale else 1f,
                                        translationX = if (page == pagerState.currentPage) zoomOffset.x else 0f,
                                        translationY = if (page == pagerState.currentPage) zoomOffset.y else 0f
                                    )
                            )
                        }
                    }

                    // Overlay AI score pill & zoom presets
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(0.5.dp, if (currentPhotoItem.photo.isRecommendedBest) StatusBestPick else Color.White.copy(alpha = 0.2f)),
                            modifier = Modifier.clickable { showExifSheet = true }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (currentPhotoItem.photo.isRecommendedBest) {
                                    Icon(Icons.Filled.Star, contentDescription = null, tint = StatusBestPick, modifier = Modifier.size(14.dp))
                                }
                                Text(
                                    text = if (currentPhotoItem.photo.analysisStatus == AnalysisStatus.DONE.name)
                                        "AI ${currentPhotoItem.photo.overallQualityScore.toInt()}分"
                                    else "待分析",
                                    style = MonoMetricStyle,
                                    color = if (currentPhotoItem.photo.isRecommendedBest) StatusBestPick else Color.White
                                )
                            }
                        }

                        // 100% / 200% / 400% zoom buttons
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(1f to "100%", 2f to "200%", 4f to "400%").forEach { (preset, label) ->
                                val active = kotlin.math.abs(zoomScale - preset) < 0.25f
                                Surface(
                                    color = if (active) AmberGold else Color.Black.copy(alpha = 0.68f),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.clickable {
                                        zoomScale = preset
                                        if (preset <= 1f) zoomOffset = Offset.Zero
                                    }
                                ) {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) Color.Black else Color.White,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            if (isFullScreen) {
                                Surface(
                                    color = Color.Black.copy(alpha = 0.68f),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.clickable { isFullScreen = false }
                                ) {
                                    Icon(
                                        Icons.Filled.FullscreenExit,
                                        contentDescription = "退出全螢幕",
                                        tint = Color.White,
                                        modifier = Modifier.padding(4.dp).size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Prev / Next quick overlay arrows
                    if (safeIndex > 0) {
                        IconButton(
                            onClick = { scope.launch { pagerState.animateScrollToPage(safeIndex - 1) } },
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(4.dp)
                                .background(Color.Black.copy(alpha = 0.4f), CircleShape)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上一張", tint = Color.White)
                        }
                    }
                    if (safeIndex < filteredPhotos.lastIndex) {
                        IconButton(
                            onClick = { scope.launch { pagerState.animateScrollToPage(safeIndex + 1) } },
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(4.dp)
                                .background(Color.Black.copy(alpha = 0.4f), CircleShape)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下一張", tint = Color.White)
                        }
                    }

                    if (!isFullScreen && currentPhotoItem.photo.recommendationReason.isNotBlank()) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.68f),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(8.dp)
                        ) {
                            Text(
                                text = currentPhotoItem.photo.recommendationReason,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.9f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // Lower Review Controls & Bottom Thumbnail Filmstrip
                if (!isFullScreen) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            // Stars + Favorite + Note
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    for (s in 1..5) {
                                        IconButton(
                                            onClick = {
                                                val next = if (currentPhotoItem.rating == s) 0 else s
                                                onSetRating(currentPhotoItem.photo.id, next)
                                            },
                                            modifier = Modifier.testTag("star_rating_$s")
                                        ) {
                                            Icon(
                                                imageVector = if (s <= currentPhotoItem.rating) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                                contentDescription = "${s} 星",
                                                tint = if (s <= currentPhotoItem.rating) AmberGold else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                }
                                Row {
                                    IconButton(
                                        onClick = { onToggleFavorite(currentPhotoItem.photo.id) },
                                        modifier = Modifier.testTag("review_favorite_button")
                                    ) {
                                        Icon(
                                            imageVector = if (currentPhotoItem.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                            contentDescription = "收藏",
                                            tint = if (currentPhotoItem.isFavorite) StatusFavorite else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = { showNoteDialog = true },
                                        modifier = Modifier.testTag("review_note_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.EditNote,
                                            contentDescription = "備註",
                                            tint = if (currentPhotoItem.note.isNotBlank()) AmberGold else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            // Pass / Reject / Pending Buttons
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val approved = currentPhotoItem.status == ReviewStatus.APPROVED
                                val rejected = currentPhotoItem.status == ReviewStatus.REJECTED
                                val pending = currentPhotoItem.status == ReviewStatus.PENDING

                                Button(
                                    onClick = { onSetStatus(currentPhotoItem.photo.id, ReviewStatus.APPROVED) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (approved) StatusApproved else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = if (approved) Color.Black else StatusApproved
                                    ),
                                    modifier = Modifier.weight(1f).height(44.dp).testTag("review_approve_button")
                                ) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("通過")
                                }
                                Button(
                                    onClick = { onSetStatus(currentPhotoItem.photo.id, ReviewStatus.REJECTED) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (rejected) StatusRejected else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = if (rejected) Color.White else StatusRejected
                                    ),
                                    modifier = Modifier.weight(1f).height(44.dp).testTag("review_reject_button")
                                ) {
                                    Icon(Icons.Outlined.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("不通過")
                                }
                                Button(
                                    onClick = { onSetStatus(currentPhotoItem.photo.id, ReviewStatus.PENDING) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (pending) AmberGold else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = if (pending) Color.Black else MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.weight(0.8f).height(44.dp)
                                ) {
                                    Text("待審")
                                }
                            }

                            // Issue Tags Horizontal Chips
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                itemsIndexed(IssueTag.entries) { _, tag ->
                                    val selected = tag in currentPhotoItem.issueTags
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onToggleIssueTag(currentPhotoItem.photo.id, tag) },
                                        label = { Text(tag.labelZh, style = MaterialTheme.typography.labelSmall) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = StatusRejected.copy(alpha = 0.25f),
                                            selectedLabelColor = StatusRejected
                                        )
                                    )
                                }
                            }

                            // Bottom Thumbnail Filmstrip
                            LazyRow(
                                state = stripState,
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                itemsIndexed(filteredPhotos, key = { _, it -> it.photo.id }) { idx, item ->
                                    val isCurrent = idx == safeIndex
                                    val statusDotColor = when (item.status) {
                                        ReviewStatus.APPROVED -> StatusApproved
                                        ReviewStatus.REJECTED -> StatusRejected
                                        ReviewStatus.PENDING -> Color.Transparent
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(54.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .border(
                                                width = if (isCurrent) 2.dp else 0.5.dp,
                                                color = if (isCurrent) AmberGold else MaterialTheme.colorScheme.outlineVariant,
                                                shape = RoundedCornerShape(6.dp)
                                            )
                                            .clickable {
                                                scope.launch { pagerState.animateScrollToPage(idx) }
                                            }
                                    ) {
                                        PhotoThumbnailView(
                                            thumbnailPath = item.photo.thumbnailPath,
                                            fallbackUri = item.photo.sourceUri,
                                            contentDescription = item.photo.fileName,
                                            isDecodeError = item.photo.analysisStatus == AnalysisStatus.DECODE_ERROR.name,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        if (statusDotColor != Color.Transparent) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(3.dp)
                                                    .size(9.dp)
                                                    .background(statusDotColor, CircleShape)
                                                    .border(1.dp, Color.Black, CircleShape)
                                            )
                                        }
                                        if (item.photo.isRecommendedBest) {
                                            Icon(
                                                Icons.Filled.Star,
                                                contentDescription = null,
                                                tint = StatusBestPick,
                                                modifier = Modifier.align(Alignment.TopEnd).padding(2.dp).size(11.dp)
                                            )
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

    if (showExifSheet) {
        PhotoExifAndAiSheet(photo = currentPhotoItem.photo, onDismiss = { showExifSheet = false })
    }

    if (showNoteDialog) {
        var noteText by remember(currentPhotoItem.photo.id) { mutableStateOf(currentPhotoItem.note) }
        AlertDialog(
            onDismissRequest = { showNoteDialog = false },
            title = { Text("照片備註 · ${currentPhotoItem.photo.fileName}") },
            text = {
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("文字備註") },
                    placeholder = { Text("記錄修圖重點、客戶意見或問題描述…") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            dismissButton = { TextButton(onClick = { showNoteDialog = false }) { Text("取消") } },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveNote(currentPhotoItem.photo.id, noteText.trim())
                        showNoteDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = Color(0xFF1A1100))
                ) { Text("儲存備註") }
            }
        )
    }
}

@Composable
private fun ReviewTopBar(
    projectName: String,
    subtitle: String,
    displayMode: ReviewDisplayMode,
    isFullScreen: Boolean,
    onBack: () -> Unit,
    onChangeDisplayMode: (ReviewDisplayMode) -> Unit,
    onOpenExif: () -> Unit,
    onToggleFullScreen: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(projectName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MonoMetricStyle, color = AmberGold)
            }
            IconButton(
                onClick = {
                    val next = if (displayMode == ReviewDisplayMode.GRID) ReviewDisplayMode.SINGLE else ReviewDisplayMode.GRID
                    onChangeDisplayMode(next)
                }
            ) {
                Icon(
                    Icons.Filled.GridView,
                    contentDescription = "縮圖網格模式",
                    tint = if (displayMode == ReviewDisplayMode.GRID) AmberGold else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = {
                    val next = when (displayMode) {
                        ReviewDisplayMode.COMPARE_2 -> ReviewDisplayMode.COMPARE_4
                        ReviewDisplayMode.COMPARE_4 -> ReviewDisplayMode.SINGLE
                        else -> ReviewDisplayMode.COMPARE_2
                    }
                    onChangeDisplayMode(next)
                }
            ) {
                Icon(
                    Icons.Filled.Compare,
                    contentDescription = "切換雙張/四張同步比較",
                    tint = if (displayMode == ReviewDisplayMode.COMPARE_2 || displayMode == ReviewDisplayMode.COMPARE_4) StatusInfo else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onOpenExif) {
                Icon(Icons.Filled.Info, contentDescription = "EXIF 與 AI 資訊", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onToggleFullScreen) {
                Icon(
                    if (isFullScreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                    contentDescription = "全螢幕預覽",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
