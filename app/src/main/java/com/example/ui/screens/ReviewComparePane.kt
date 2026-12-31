package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.db.AnalysisStatus
import com.example.data.db.PhotoWithDetails
import com.example.data.db.ReviewStatus
import com.example.ui.components.MiniStarsAndFav
import com.example.ui.components.PhotoThumbnailView
import com.example.ui.theme.AmberGold
import com.example.ui.theme.StatusApproved
import com.example.ui.theme.StatusBestPick
import com.example.ui.theme.StatusRejected

@Composable
fun ReviewGridMode(
    photos: List<PhotoWithDetails>,
    onSelectPhoto: (Int) -> Unit,
    onBatchStatus: (List<Long>, ReviewStatus) -> Unit
) {
    var multiSelectMode by remember { mutableStateOf(false) }
    val selectedIds = remember { mutableStateListOf<Long>() }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("共 ${photos.size} 張", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = multiSelectMode,
                    onClick = {
                        multiSelectMode = !multiSelectMode
                        if (!multiSelectMode) selectedIds.clear()
                    },
                    label = { Text(if (multiSelectMode) "結束批次 (${selectedIds.size})" else "批次選取") }
                )
                if (multiSelectMode) {
                    FilterChip(
                        selected = selectedIds.size == photos.size,
                        onClick = {
                            if (selectedIds.size == photos.size) selectedIds.clear()
                            else {
                                selectedIds.clear()
                                selectedIds.addAll(photos.map { it.photo.id })
                            }
                        },
                        label = { Text("全選") }
                    )
                }
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 110.dp),
            contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f)
        ) {
            itemsIndexed(photos, key = { _, item -> item.photo.id }) { idx, item ->
                val isSelected = item.photo.id in selectedIds
                val borderColor = when {
                    isSelected -> AmberGold
                    item.status == ReviewStatus.APPROVED -> StatusApproved
                    item.status == ReviewStatus.REJECTED -> StatusRejected
                    else -> Color.Transparent
                }

                Box(
                    modifier = Modifier
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            if (multiSelectMode) {
                                if (isSelected) selectedIds.remove(item.photo.id) else selectedIds.add(item.photo.id)
                            } else {
                                onSelectPhoto(idx)
                            }
                        }
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(if (borderColor != Color.Transparent) 2.dp else 0.dp, borderColor),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        PhotoThumbnailView(
                            thumbnailPath = item.photo.thumbnailPath,
                            fallbackUri = item.photo.sourceUri,
                            contentDescription = item.photo.fileName,
                            isDecodeError = item.photo.analysisStatus == AnalysisStatus.DECODE_ERROR.name,
                            formatBadge = item.photo.format,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Best pick star
                    if (item.photo.isRecommendedBest) {
                        Surface(
                            color = StatusBestPick,
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                        ) {
                            Icon(Icons.Filled.Star, contentDescription = "最佳推薦", tint = Color.Black, modifier = Modifier.size(14.dp).padding(1.dp))
                        }
                    }

                    // Selection checkbox overlay
                    if (multiSelectMode) {
                        Icon(
                            imageVector = if (isSelected) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                            contentDescription = null,
                            tint = if (isSelected) AmberGold else Color.White,
                            modifier = Modifier.align(Alignment.TopStart).padding(4.dp).size(22.dp)
                        )
                    }

                    // Bottom telemetry bar
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.68f))
                            .padding(horizontal = 5.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (item.photo.analysisStatus == AnalysisStatus.DONE.name) "${item.photo.overallQualityScore.toInt()}分" else "—",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                        MiniStarsAndFav(item.rating, item.isFavorite)
                    }
                }
            }
        }

        if (multiSelectMode && selectedIds.isNotEmpty()) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 4.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            onBatchStatus(selectedIds.toList(), ReviewStatus.APPROVED)
                            selectedIds.clear()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StatusApproved, contentColor = Color.Black),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("批次通過")
                    }
                    Button(
                        onClick = {
                            onBatchStatus(selectedIds.toList(), ReviewStatus.REJECTED)
                            selectedIds.clear()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StatusRejected),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Outlined.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("批次不通過")
                    }
                    OutlinedButton(
                        onClick = {
                            onBatchStatus(selectedIds.toList(), ReviewStatus.PENDING)
                            selectedIds.clear()
                        },
                        modifier = Modifier.height(44.dp)
                    ) {
                        Text("待審")
                    }
                }
            }
        }
    }
}

/**
 * Synchronized 2-photo or 4-photo comparison view where pinch-to-zoom, pan,
 * and 100%/200%/400% zoom buttons apply identically to all panels simultaneously.
 */
@Composable
fun SynchronizedComparePane(
    photos: List<PhotoWithDetails>,
    count: Int, // 2 or 4
    initialIndex: Int,
    onPickBest: (Long) -> Unit,
    onReject: (Long) -> Unit
) {
    val safePhotos = remember(photos, count, initialIndex) {
        if (photos.isEmpty()) emptyList()
        else (0 until minOf(count, photos.size)).map { offset ->
            photos[(initialIndex + offset) % photos.size]
        }
    }

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val newScale = (scale * zoomChange).coerceIn(1f, 5f)
        scale = newScale
        offset = if (newScale > 1.01f) offset + panChange else Offset.Zero
    }

    Column(Modifier.fillMaxSize()) {
        // Shared Sync Zoom Toolbar
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "同步縮放比較 (${(scale * 100).toInt()}%)",
                    style = MaterialTheme.typography.labelLarge,
                    color = AmberGold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1f to "100%", 2f to "200%", 4f to "400%").forEach { (preset, label) ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (kotlin.math.abs(scale - preset) < 0.25f) AmberGold else MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier.clickable {
                                scale = preset
                                if (preset <= 1f) offset = Offset.Zero
                            }
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (kotlin.math.abs(scale - preset) < 0.25f) Color.Black else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }

        val cols = if (count <= 2) 1 else 2
        val rows = safePhotos.chunked(cols)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(6.dp)
                .transformable(state = transformState)
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = {
                        if (scale > 1.5f) {
                            scale = 1f; offset = Offset.Zero
                        } else {
                            scale = 2f
                        }
                    })
                },
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            rows.forEach { rowItems ->
                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    rowItems.forEach { item ->
                        CompareTile(
                            item = item,
                            scale = scale,
                            offset = offset,
                            onPickBest = { onPickBest(item.photo.id) },
                            onReject = { onReject(item.photo.id) },
                            modifier = Modifier.weight(1f).fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompareTile(
    item: PhotoWithDetails,
    scale: Float,
    offset: Offset,
    onPickBest: () -> Unit,
    onReject: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = when {
        item.status == ReviewStatus.APPROVED -> StatusApproved
        item.status == ReviewStatus.REJECTED -> StatusRejected
        item.photo.isRecommendedBest -> StatusBestPick
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.5.dp, borderColor),
        color = Color.Black
    ) {
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))) {
            PhotoThumbnailView(
                thumbnailPath = null, // Use full/source URI for detail inspection when zoomed!
                fallbackUri = item.photo.sourceUri,
                contentDescription = item.photo.fileName,
                isDecodeError = item.photo.analysisStatus == AnalysisStatus.DECODE_ERROR.name,
                formatBadge = item.photo.format,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    )
            )

            // Top overlay with score & file name
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    item.photo.fileName,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "總 ${item.photo.overallQualityScore.toInt()} · 銳 ${item.photo.sharpnessScore.toInt()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (item.photo.isRecommendedBest) StatusBestPick else AmberGold
                )
            }

            // Bottom quick decision row
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.68f))
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    color = StatusApproved.copy(alpha = 0.25f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.clickable(onClick = onPickBest)
                ) {
                    Text(
                        text = if (item.status == ReviewStatus.APPROVED) "✓ 已通過" else "選為最佳",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusApproved,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    color = StatusRejected.copy(alpha = 0.25f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.clickable(onClick = onReject)
                ) {
                    Text(
                        text = if (item.status == ReviewStatus.REJECTED) "✕ 不通過" else "淘汰",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusRejected,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}
