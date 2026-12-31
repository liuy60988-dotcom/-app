package com.example.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class ReviewStatus(val labelZh: String) {
    PENDING("待審核"),
    APPROVED("通過"),
    REJECTED("不通過")
}

enum class AnalysisStatus(val labelZh: String) {
    PENDING("等待分析"),
    ANALYZING("分析中"),
    DONE("已完成"),
    DECODE_ERROR("解碼失敗"),
    SKIPPED("已略過")
}

enum class TaskState(val labelZh: String) {
    IDLE("待命中"),
    RUNNING("分析中"),
    PAUSED("已暫停"),
    COMPLETED("已完成"),
    FAILED("發生錯誤"),
    CANCELLED("已取消")
}

enum class IssueTag(val code: String, val labelZh: String) {
    OUT_OF_FOCUS("OUT_OF_FOCUS", "失焦"),
    MOTION_BLUR("MOTION_BLUR", "手震"),
    UNDEREXPOSED("UNDEREXPOSED", "曝光不足"),
    OVEREXPOSED("OVEREXPOSED", "過度曝光"),
    BAD_COMPOSITION("BAD_COMPOSITION", "構圖不佳"),
    OCCLUSION("OCCLUSION", "人物遮擋"),
    BAD_EXPRESSION("BAD_EXPRESSION", "表情不佳"),
    OTHER("OTHER", "其他問題");

    companion object {
        fun fromCode(code: String): IssueTag? = entries.firstOrNull { it.code == code }
    }
}

enum class SceneType(val labelZh: String) {
    SPORTS_FIELD("球場"),
    STAGE("舞台"),
    INDOOR("室內"),
    OUTDOOR("戶外"),
    CROWD("人群"),
    EVENT("活動場景"),
    PORTRAIT("人像特寫"),
    GENERAL("一般場景")
}

@Entity(
    tableName = "projects",
    indices = [Index("updatedAtMs")]
)
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val description: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val coverThumbPath: String? = null
)

@Entity(
    tableName = "photo_groups",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class PhotoGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val projectId: Long,
    val groupNumber: Int,
    val label: String = "",
    val representativePhotoId: Long? = null,
    val bestPhotoId: Long? = null,
    val avgSimilarity: Float = 0f,
    val isUnassigned: Boolean = false,
    val isManual: Boolean = false,
    val sceneHint: String = SceneType.GENERAL.name,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "photos",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("projectId"),
        Index("groupId"),
        Index("contentHash"),
        Index("capturedAtMs")
    ]
)
data class PhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val projectId: Long,
    val groupId: Long? = null,
    val sourceUri: String,
    val fileName: String,
    val mimeType: String = "",
    val format: String = "JPG",
    val fileSizeBytes: Long = 0L,
    val contentHash: String,
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val orientation: Int = 0,
    val thumbnailPath: String? = null,
    val isRawOrDng: Boolean = false,
    val hasEmbeddedPreview: Boolean = false,
    val uriPermissionPersistent: Boolean = false,
    // EXIF (null when unavailable — never fabricated)
    val cameraMake: String? = null,
    val cameraModel: String? = null,
    val capturedAtMs: Long? = null,
    val capturedAtDisplay: String? = null,
    val shutterSpeed: String? = null,
    val aperture: String? = null,
    val iso: String? = null,
    val focalLength: String? = null,
    // Analysis state & metrics
    val analysisStatus: String = AnalysisStatus.PENDING.name,
    val analysisError: String? = null,
    val sceneType: String = SceneType.GENERAL.name,
    val sceneConfidence: Float = 0f,
    val faceCount: Int = 0,
    val overallQualityScore: Float = 0f,
    val sharpnessScore: Float = 0f,
    val focusScore: Float = 0f,
    val motionBlurScore: Float = 0f,
    val exposureScore: Float = 0f,
    val subjectCompletenessScore: Float = 0f,
    val faceSharpnessScore: Float = 0f,
    val occlusionScore: Float = 0f,
    val compositionScore: Float = 0f,
    val isRecommendedBest: Boolean = false,
    val recommendationReason: String = "",
    val suggestedIssuesCsv: String = "",
    val similarityToGroup: Float = 0f,
    val importedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "photo_embeddings",
    foreignKeys = [
        ForeignKey(
            entity = PhotoEntity::class,
            parentColumns = ["id"],
            childColumns = ["photoId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("photoId"), Index("projectId")]
)
data class PhotoEmbeddingEntity(
    @PrimaryKey val photoId: Long,
    val projectId: Long,
    val dHash: Long = 0L,
    val pHash: Long = 0L,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB)
    val visualVector: ByteArray = ByteArray(0),
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB)
    val faceSignatureVector: ByteArray = ByteArray(0),
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB)
    val faceBoxesBlob: ByteArray = ByteArray(0),
    val avgFacePoseScore: Float = 0f,
    val avgEyeOpenProb: Float = -1f,
    val avgSmileProb: Float = -1f,
    val sceneProbabilitiesCsv: String = "",
    val computedAtMs: Long = System.currentTimeMillis(),
    val modelVersion: String = "local-cv-mlkit-v1"
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PhotoEmbeddingEntity) return false
        return photoId == other.photoId &&
            projectId == other.projectId &&
            dHash == other.dHash &&
            pHash == other.pHash &&
            visualVector.contentEquals(other.visualVector) &&
            faceSignatureVector.contentEquals(other.faceSignatureVector) &&
            faceBoxesBlob.contentEquals(other.faceBoxesBlob)
    }

    override fun hashCode(): Int {
        var result = photoId.hashCode()
        result = 31 * result + projectId.hashCode()
        result = 31 * result + dHash.hashCode()
        result = 31 * result + visualVector.contentHashCode()
        return result
    }
}

@Entity(
    tableName = "reviews",
    foreignKeys = [
        ForeignKey(
            entity = PhotoEntity::class,
            parentColumns = ["id"],
            childColumns = ["photoId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId"), Index("status")]
)
data class ReviewEntity(
    @PrimaryKey val photoId: Long,
    val projectId: Long,
    val status: String = ReviewStatus.PENDING.name,
    val rating: Int = 0, // 0..5 stars
    val isFavorite: Boolean = false,
    val issueTagsCsv: String = "", // comma-separated IssueTag codes
    val reviewedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "photo_notes",
    foreignKeys = [
        ForeignKey(
            entity = PhotoEntity::class,
            parentColumns = ["id"],
            childColumns = ["photoId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("photoId"), Index("projectId")]
)
data class PhotoNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val photoId: Long,
    val projectId: Long,
    val content: String,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "analysis_tasks",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class AnalysisTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val projectId: Long,
    val state: String = TaskState.IDLE.name,
    val totalCount: Int = 0,
    val processedCount: Int = 0,
    val failedCount: Int = 0,
    val currentFileName: String = "",
    val modeName: String = "BALANCED",
    val activeResolutionPx: Int = 384,
    val activeBackend: String = "CPU",
    val thermalNote: String = "",
    val workRequestId: String? = null,
    val startedAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val message: String = ""
)

data class ProjectStats(
    val projectId: Long,
    val totalPhotos: Int = 0,
    val analyzedPhotos: Int = 0,
    val errorPhotos: Int = 0,
    val reviewedPhotos: Int = 0,
    val pendingReviewPhotos: Int = 0,
    val approvedPhotos: Int = 0,
    val rejectedPhotos: Int = 0,
    val favoritePhotos: Int = 0,
    val groupCount: Int = 0,
    val unassignedCount: Int = 0
) {
    val analysisProgress: Float get() = if (totalPhotos == 0) 0f else (analyzedPhotos + errorPhotos).toFloat() / totalPhotos
    val reviewProgress: Float get() = if (totalPhotos == 0) 0f else reviewedPhotos.toFloat() / totalPhotos
    val approvalRate: Float get() = if (reviewedPhotos == 0) 0f else approvedPhotos.toFloat() / reviewedPhotos
}

data class PhotoWithDetails(
    val photo: PhotoEntity,
    val review: ReviewEntity? = null,
    val note: String = ""
) {
    val status: ReviewStatus
        get() = review?.status?.let { runCatching { ReviewStatus.valueOf(it) }.getOrNull() } ?: ReviewStatus.PENDING
    val rating: Int get() = review?.rating ?: 0
    val isFavorite: Boolean get() = review?.isFavorite ?: false
    val issueTags: Set<IssueTag>
        get() = review?.issueTagsCsv
            ?.split(",")
            ?.filter { it.isNotBlank() }
            ?.mapNotNull { IssueTag.fromCode(it) }
            ?.toSet()
            ?: emptySet()
}

data class RecentReviewItem(
    val photoId: Long,
    val projectId: Long,
    val projectName: String,
    val fileName: String,
    val thumbnailPath: String?,
    val status: ReviewStatus,
    val rating: Int,
    val isFavorite: Boolean,
    val reviewedAtMs: Long
)
