package com.example.domain

import android.content.Context
import com.example.data.db.IssueTag
import com.example.data.db.PhotoEntity
import com.example.data.db.PhotoGroupEntity
import com.example.data.db.PhotoWithDetails
import com.example.data.db.ProjectEntity
import com.example.data.db.ProjectStats
import com.example.data.db.ReviewStatus
import com.example.data.db.SceneType
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CsvExporter {

    fun buildReportCsv(
        project: ProjectEntity,
        stats: ProjectStats,
        groups: List<PhotoGroupEntity>,
        photos: List<PhotoWithDetails>
    ): String {
        val groupMap = groups.associateBy { it.id }
        val sb = StringBuilder()
        // UTF-8 BOM so Microsoft Excel opens Traditional Chinese cleanly
        sb.append('\uFEFF')

        val exportDate = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.TAIWAN).format(Date())
        sb.appendLine("AI Photo Review 審核報告")
        sb.appendLine("專案名稱,${esc(project.name)}")
        sb.appendLine("匯出時間,$exportDate")
        sb.appendLine("照片總數,${stats.totalPhotos},已分析,${stats.analyzedPhotos},已審核,${stats.reviewedPhotos},待審核,${stats.pendingReviewPhotos},通過,${stats.approvedPhotos},不通過,${stats.rejectedPhotos},收藏,${stats.favoritePhotos},通過率,${"%.1f".format(stats.approvalRate * 100)}%")
        sb.appendLine()

        sb.appendLine(
            listOf(
                "檔名", "格式", "群組", "群組相似度(%)", "AI 場景", "偵測人臉數",
                "AI 總分", "清晰度", "對焦", "抗手震", "曝光", "人物完整度",
                "臉部清晰", "無遮擋", "構圖", "AI 推薦最佳", "推薦原因",
                "審核狀態", "星級", "收藏", "問題標記", "備註",
                "拍攝時間", "相機", "快門", "光圈", "ISO", "焦距", "解析度"
            ).joinToString(",") { esc(it) }
        )

        val approvedNames = mutableListOf<String>()
        val rejectedNames = mutableListOf<String>()

        photos.forEach { item ->
            val p: PhotoEntity = item.photo
            val g = p.groupId?.let { groupMap[it] }
            val groupLabel = when {
                g == null || g.isUnassigned -> "待分類區"
                else -> g.label.ifBlank { "第 ${g.groupNumber} 組" }
            }
            val sceneLabel = runCatching { SceneType.valueOf(p.sceneType).labelZh }.getOrDefault(p.sceneType)
            val statusLabel = item.status.labelZh
            if (item.status == ReviewStatus.APPROVED) approvedNames += p.fileName
            if (item.status == ReviewStatus.REJECTED) rejectedNames += p.fileName

            val issuesText = item.issueTags.joinToString(" / ") { it.labelZh }
            val cameraText = listOfNotNull(p.cameraMake, p.cameraModel).joinToString(" ").ifBlank { "未提供" }
            val resText = if (p.widthPx > 0 && p.heightPx > 0) "${p.widthPx}x${p.heightPx}" else "未提供"

            sb.appendLine(
                listOf(
                    p.fileName,
                    p.format,
                    groupLabel,
                    "${"%.1f".format(p.similarityToGroup * 100)}",
                    sceneLabel,
                    p.faceCount.toString(),
                    "${"%.1f".format(p.overallQualityScore)}",
                    "${"%.0f".format(p.sharpnessScore)}",
                    "${"%.0f".format(p.focusScore)}",
                    "${"%.0f".format(p.motionBlurScore)}",
                    "${"%.0f".format(p.exposureScore)}",
                    "${"%.0f".format(p.subjectCompletenessScore)}",
                    "${"%.0f".format(p.faceSharpnessScore)}",
                    "${"%.0f".format(p.occlusionScore)}",
                    "${"%.0f".format(p.compositionScore)}",
                    if (p.isRecommendedBest) "是" else "否",
                    p.recommendationReason,
                    statusLabel,
                    item.rating.toString(),
                    if (item.isFavorite) "是" else "否",
                    issuesText,
                    item.note,
                    p.capturedAtDisplay ?: "未提供",
                    cameraText,
                    p.shutterSpeed ?: "未提供",
                    p.aperture ?: "未提供",
                    p.iso ?: "未提供",
                    p.focalLength ?: "未提供",
                    resText
                ).joinToString(",") { esc(it) }
            )
        }

        sb.appendLine()
        sb.appendLine("通過照片清單 (${approvedNames.size}),${esc(approvedNames.joinToString(" | "))}")
        sb.appendLine("不通過照片清單 (${rejectedNames.size}),${esc(rejectedNames.joinToString(" | "))}")

        return sb.toString()
    }

    fun writeReportToCache(context: Context, projectName: String, csvContent: String): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeName = projectName.replace(Regex("[^\\p{L}\\p{N}_-]+"), "_").take(32).ifBlank { "project" }
        val file = File(dir, "AI_Photo_Review_${safeName}_${System.currentTimeMillis()}.csv")
        file.writeText(csvContent, Charsets.UTF_8)
        return file
    }

    private fun esc(value: String): String {
        val needsQuote = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        return if (needsQuote) "\"${value.replace("\"", "\"\"")}\"" else value
    }
}
