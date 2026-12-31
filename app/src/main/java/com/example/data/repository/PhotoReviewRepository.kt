package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.data.db.AnalysisStatus
import com.example.data.db.AnalysisTaskEntity
import com.example.data.db.IssueTag
import com.example.data.db.PhotoEmbeddingEntity
import com.example.data.db.PhotoEntity
import com.example.data.db.PhotoGroupEntity
import com.example.data.db.PhotoNoteEntity
import com.example.data.db.PhotoReviewDatabase
import com.example.data.db.PhotoWithDetails
import com.example.data.db.ProjectEntity
import com.example.data.db.ProjectStats
import com.example.data.db.RecentReviewItem
import com.example.data.db.ReviewEntity
import com.example.data.db.ReviewStatus
import com.example.data.db.TaskState
import com.example.domain.CsvExporter
import com.example.domain.GroupingEngine
import com.example.image.PhotoDecoder
import com.example.settings.SimilarityWeights
import com.example.workers.PhotoAnalysisWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

data class ImportSummary(
    val importedCount: Int,
    val duplicateSkippedCount: Int,
    val errorCount: Int,
    val firstErrorMessage: String? = null
)

class PhotoReviewRepository(
    private val context: Context,
    private val db: PhotoReviewDatabase
) {
    private val projectDao = db.projectDao()
    private val photoDao = db.photoDao()
    private val groupDao = db.photoGroupDao()
    private val embeddingDao = db.photoEmbeddingDao()
    private val reviewDao = db.reviewDao()
    private val noteDao = db.photoNoteDao()
    private val taskDao = db.analysisTaskDao()

    val allProjects: Flow<List<ProjectEntity>> = projectDao.observeAllProjects()
    val globalTotalPhotos: Flow<Int> = photoDao.observeTotalPhotoCount()
    val globalPendingReviewCount: Flow<Int> = photoDao.observeGlobalPendingReviewCount()
    val latestGlobalTask: Flow<AnalysisTaskEntity?> = taskDao.observeLatestTaskGlobal()

    val recentReviews: Flow<List<RecentReviewItem>> = reviewDao.observeRecentReviewRows(20).map { rows ->
        rows.map { r ->
            RecentReviewItem(
                photoId = r.photoId,
                projectId = r.projectId,
                projectName = r.projectName,
                fileName = r.fileName,
                thumbnailPath = r.thumbnailPath,
                status = runCatching { ReviewStatus.valueOf(r.status) }.getOrDefault(ReviewStatus.PENDING),
                rating = r.rating,
                isFavorite = r.isFavorite,
                reviewedAtMs = r.reviewedAtMs
            )
        }
    }

    fun observeProjectById(projectId: Long): Flow<ProjectEntity?> = projectDao.observeProjectById(projectId)

    fun observeGroupsForProject(projectId: Long): Flow<List<PhotoGroupEntity>> =
        groupDao.observeGroupsByProject(projectId)

    fun observeLatestTaskForProject(projectId: Long): Flow<AnalysisTaskEntity?> =
        taskDao.observeLatestTaskForProject(projectId)

    fun observePhotosWithDetails(projectId: Long): Flow<List<PhotoWithDetails>> = combine(
        photoDao.observePhotosByProject(projectId),
        reviewDao.observeReviewsByProject(projectId),
        noteDao.observeNotesByProject(projectId)
    ) { photos, reviews, notes ->
        val reviewMap = reviews.associateBy { it.photoId }
        val noteMap = notes.groupBy { it.photoId }.mapValues { (_, list) -> list.first().content }
        photos.map { photo ->
            PhotoWithDetails(
                photo = photo,
                review = reviewMap[photo.id],
                note = noteMap[photo.id] ?: ""
            )
        }
    }

    fun observeProjectStats(projectId: Long): Flow<ProjectStats> = combine(
        photoDao.observePhotosByProject(projectId),
        reviewDao.observeReviewsByProject(projectId),
        groupDao.observeGroupsByProject(projectId)
    ) { photos, reviews, groups ->
        computeStats(projectId, photos, reviews, groups)
    }

    private fun computeStats(
        projectId: Long,
        photos: List<PhotoEntity>,
        reviews: List<ReviewEntity>,
        groups: List<PhotoGroupEntity>
    ): ProjectStats {
        val reviewMap = reviews.associateBy { it.photoId }
        var approved = 0
        var rejected = 0
        var favorites = 0
        photos.forEach { p ->
            val r = reviewMap[p.id]
            when (r?.status) {
                ReviewStatus.APPROVED.name -> approved++
                ReviewStatus.REJECTED.name -> rejected++
            }
            if (r?.isFavorite == true) favorites++
        }
        val reviewed = approved + rejected
        val unassignedGroupIds = groups.filter { it.isUnassigned }.map { it.id }.toSet()
        val unassignedCount = photos.count { it.groupId == null || it.groupId in unassignedGroupIds }
        return ProjectStats(
            projectId = projectId,
            totalPhotos = photos.size,
            analyzedPhotos = photos.count { it.analysisStatus == AnalysisStatus.DONE.name },
            errorPhotos = photos.count { it.analysisStatus == AnalysisStatus.DECODE_ERROR.name },
            reviewedPhotos = reviewed,
            pendingReviewPhotos = (photos.size - reviewed).coerceAtLeast(0),
            approvedPhotos = approved,
            rejectedPhotos = rejected,
            favoritePhotos = favorites,
            groupCount = groups.count { !it.isUnassigned },
            unassignedCount = unassignedCount
        )
    }

    suspend fun createProject(name: String, description: String = ""): Long = withContext(Dispatchers.IO) {
        val id = projectDao.insertProject(
            ProjectEntity(
                name = name.trim().ifBlank { "未命名拍攝專案" },
                description = description.trim()
            )
        )
        // Ensure a 待分類區 bucket exists from day 1
        groupDao.insertGroup(
            PhotoGroupEntity(
                projectId = id,
                groupNumber = 0,
                label = "待分類區",
                isUnassigned = true
            )
        )
        id
    }

    suspend fun renameProject(projectId: Long, newName: String) = withContext(Dispatchers.IO) {
        if (newName.isNotBlank()) projectDao.renameProject(projectId, newName.trim())
    }

    suspend fun deleteProject(projectId: Long) = withContext(Dispatchers.IO) {
        WorkManager.getInstance(context).cancelUniqueWork(PhotoAnalysisWorker.workNameFor(projectId))
        projectDao.deleteProjectById(projectId)
    }

    /**
     * Imports single or hundreds/thousands of URIs safely without modifying originals.
     * Takes persistable URI permission when granted by SAF, detects duplicates via SHA-256 hash,
     * reads EXIF, generates downsampled disk thumbnails, and schedules WorkManager analysis.
     */
    suspend fun importPhotos(
        projectId: Long,
        uris: List<Uri>,
        onProgress: ((current: Int, total: Int, fileName: String) -> Unit)? = null
    ): ImportSummary = withContext(Dispatchers.IO) {
        val existingHashes = photoDao.getContentHashesForProject(projectId).toMutableSet()
        val unassignedGroup = groupDao.getUnassignedGroup(projectId) ?: run {
            val id = groupDao.insertGroup(
                PhotoGroupEntity(projectId = projectId, groupNumber = 0, label = "待分類區", isUnassigned = true)
            )
            PhotoGroupEntity(id = id, projectId = projectId, groupNumber = 0, label = "待分類區", isUnassigned = true)
        }

        var imported = 0
        var duplicates = 0
        var errors = 0
        var firstError: String? = null
        var firstCover: String? = null

        uris.forEachIndexed { idx, uri ->
            val hasPersistent = runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                true
            }.getOrDefault(false)

            val meta = PhotoDecoder.readMetadata(context, uri)
            if (meta == null) {
                errors++
                if (firstError == null) firstError = "無法讀取檔案內容：${uri.lastPathSegment ?: uri}"
                return@forEachIndexed
            }
            onProgress?.invoke(idx + 1, uris.size, meta.fileName)

            if (existingHashes.contains(meta.contentHash)) {
                duplicates++
                return@forEachIndexed
            }
            existingHashes.add(meta.contentHash)

            val (thumbPath, thumbError) = PhotoDecoder.generateAndSaveThumbnail(
                context = context,
                uri = uri,
                contentHash = meta.contentHash,
                orientation = meta.orientation,
                isRawOrDng = meta.isRawOrDng,
                maxSizePx = 512
            )

            val status = if (thumbPath != null) AnalysisStatus.PENDING.name else AnalysisStatus.DECODE_ERROR.name
            if (thumbPath == null) {
                errors++
                if (firstError == null) firstError = thumbError
            } else if (firstCover == null) {
                firstCover = thumbPath
            }

            photoDao.insertPhoto(
                PhotoEntity(
                    projectId = projectId,
                    groupId = unassignedGroup.id,
                    sourceUri = uri.toString(),
                    fileName = meta.fileName,
                    mimeType = meta.mimeType,
                    format = meta.format,
                    fileSizeBytes = meta.fileSizeBytes,
                    contentHash = meta.contentHash,
                    widthPx = meta.widthPx,
                    heightPx = meta.heightPx,
                    orientation = meta.orientation,
                    thumbnailPath = thumbPath,
                    isRawOrDng = meta.isRawOrDng,
                    hasEmbeddedPreview = meta.hasEmbeddedPreview,
                    uriPermissionPersistent = hasPersistent,
                    cameraMake = meta.cameraMake,
                    cameraModel = meta.cameraModel,
                    capturedAtMs = meta.capturedAtMs,
                    capturedAtDisplay = meta.capturedAtDisplay,
                    shutterSpeed = meta.shutterSpeed,
                    aperture = meta.aperture,
                    iso = meta.iso,
                    focalLength = meta.focalLength,
                    analysisStatus = status,
                    analysisError = thumbError
                )
            )
            imported++
        }

        if (firstCover != null) {
            val proj = projectDao.getProjectById(projectId)
            if (proj?.coverThumbPath.isNullOrBlank()) {
                projectDao.updateCover(projectId, firstCover)
            } else {
                projectDao.touchProject(projectId)
            }
        } else {
            projectDao.touchProject(projectId)
        }

        ImportSummary(imported, duplicates, errors, firstError)
    }

    fun startOrResumeAnalysis(projectId: Long) {
        val request = OneTimeWorkRequestBuilder<PhotoAnalysisWorker>()
            .setInputData(workDataOf(PhotoAnalysisWorker.KEY_PROJECT_ID to projectId))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            PhotoAnalysisWorker.workNameFor(projectId),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    suspend fun pauseAnalysis(projectId: Long) = withContext(Dispatchers.IO) {
        taskDao.getLatestTaskForProject(projectId)?.let {
            taskDao.updateTaskState(it.id, TaskState.PAUSED.name, "分析已暫停，可隨時繼續")
        }
        WorkManager.getInstance(context).cancelUniqueWork(PhotoAnalysisWorker.workNameFor(projectId))
    }

    suspend fun getPendingAnalysisPhotos(projectId: Long): List<PhotoEntity> =
        photoDao.getPendingAnalysisPhotos(projectId)

    suspend fun getLatestTaskForProject(projectId: Long): AnalysisTaskEntity? =
        taskDao.getLatestTaskForProject(projectId)

    suspend fun insertTask(task: AnalysisTaskEntity): Long = taskDao.insertTask(task)

    suspend fun updateTask(task: AnalysisTaskEntity) = taskDao.updateTask(task)

    suspend fun updateTaskState(taskId: Long, state: String, message: String) =
        taskDao.updateTaskState(taskId, state, message)

    suspend fun updatePhotoAnalysisStatus(photoId: Long, status: String, error: String?) =
        photoDao.updateAnalysisStatus(photoId, status, error)

    suspend fun saveSingleAnalysisResult(photo: PhotoEntity, embedding: PhotoEmbeddingEntity?) =
        withContext(Dispatchers.IO) {
            photoDao.updatePhoto(photo)
            embedding?.let { embeddingDao.upsertEmbedding(it) }
        }

    suspend fun runAutoGrouping(
        projectId: Long,
        weights: SimilarityWeights,
        threshold: Float
    ) = withContext(Dispatchers.IO) {
        val photos = photoDao.getPhotosByProject(projectId)
        val embeddings = embeddingDao.getEmbeddingsByProject(projectId).associateBy { it.photoId }
        val result = GroupingEngine.clusterPhotos(projectId, photos, embeddings, weights, threshold)

        groupDao.deleteAllGroupsForProject(projectId)
        photoDao.clearBestFlagsForProject(projectId)

        val newGroupIds = groupDao.insertGroups(result.groups)
        result.photoAssignments.forEach { (photoId, pair) ->
            val targetGroupId = newGroupIds.getOrNull(pair.first)
            photoDao.updatePhotoGroup(photoId, targetGroupId, pair.second)
        }
        result.bestPhotoIds.forEach { photoId ->
            photoDao.markBestPhoto(photoId)
        }
        projectDao.touchProject(projectId)
    }

    suspend fun createManualGroup(projectId: Long, name: String, photoIds: List<Long> = emptyList()): Long =
        withContext(Dispatchers.IO) {
            val nextNum = groupDao.getMaxGroupNumber(projectId) + 1
            val label = name.trim().ifBlank { "第 $nextNum 組" }
            val gid = groupDao.insertGroup(
                PhotoGroupEntity(
                    projectId = projectId,
                    groupNumber = nextNum,
                    label = label,
                    representativePhotoId = photoIds.firstOrNull(),
                    isUnassigned = false,
                    isManual = true
                )
            )
            photoIds.forEach { photoDao.updatePhotoGroup(it, gid, 1f) }
            recalculateGroupBest(gid)
            gid
        }

    suspend fun mergeGroups(projectId: Long, sourceGroupId: Long, targetGroupId: Long) =
        withContext(Dispatchers.IO) {
            if (sourceGroupId == targetGroupId) return@withContext
            val source = groupDao.getGroupById(sourceGroupId) ?: return@withContext
            if (source.isUnassigned) return@withContext
            photoDao.moveGroupPhotos(sourceGroupId, targetGroupId)
            groupDao.deleteGroupById(sourceGroupId)
            recalculateGroupBest(targetGroupId)
            projectDao.touchProject(projectId)
        }

    suspend fun splitGroup(projectId: Long, groupId: Long, photoIdsToMoveOut: List<Long>) =
        withContext(Dispatchers.IO) {
            if (photoIdsToMoveOut.isEmpty()) return@withContext
            val nextNum = groupDao.getMaxGroupNumber(projectId) + 1
            val newGid = groupDao.insertGroup(
                PhotoGroupEntity(
                    projectId = projectId,
                    groupNumber = nextNum,
                    label = "第 $nextNum 組 (拆分)",
                    representativePhotoId = photoIdsToMoveOut.firstOrNull(),
                    isUnassigned = false,
                    isManual = true
                )
            )
            photoIdsToMoveOut.forEach { photoDao.updatePhotoGroup(it, newGid, 0.85f) }
            recalculateGroupBest(groupId)
            recalculateGroupBest(newGid)
        }

    suspend fun movePhotoToGroup(projectId: Long, photoId: Long, targetGroupId: Long) =
        withContext(Dispatchers.IO) {
            val photo = photoDao.getPhotoById(photoId) ?: return@withContext
            val oldGroupId = photo.groupId
            photoDao.updatePhotoGroup(photoId, targetGroupId, 1f)
            oldGroupId?.let { recalculateGroupBest(it) }
            recalculateGroupBest(targetGroupId)
            projectDao.touchProject(projectId)
        }

    suspend fun removePhotoFromGroup(projectId: Long, photoId: Long) = withContext(Dispatchers.IO) {
        val unassigned = groupDao.getUnassignedGroup(projectId) ?: run {
            val id = groupDao.insertGroup(
                PhotoGroupEntity(projectId = projectId, groupNumber = 0, label = "待分類區", isUnassigned = true)
            )
            PhotoGroupEntity(id = id, projectId = projectId, groupNumber = 0, label = "待分類區", isUnassigned = true)
        }
        movePhotoToGroup(projectId, photoId, unassigned.id)
    }

    private suspend fun recalculateGroupBest(groupId: Long) {
        val group = groupDao.getGroupById(groupId) ?: return
        val members = photoDao.getPhotosByGroup(groupId)
        if (members.isEmpty()) {
            if (!group.isUnassigned) groupDao.deleteGroupById(groupId)
            return
        }
        val best = members.maxByOrNull { it.overallQualityScore }
        groupDao.updateGroup(
            group.copy(
                representativePhotoId = best?.id ?: members.first().id,
                bestPhotoId = if (group.isUnassigned) null else best?.id
            )
        )
    }

    suspend fun setReviewStatus(photoId: Long, projectId: Long, status: ReviewStatus) =
        withContext(Dispatchers.IO) {
            val current = reviewDao.getReviewByPhotoId(photoId)
                ?: ReviewEntity(photoId = photoId, projectId = projectId)
            reviewDao.upsertReview(current.copy(status = status.name, reviewedAtMs = System.currentTimeMillis()))
            projectDao.touchProject(projectId)
        }

    suspend fun batchSetReviewStatus(photoIds: List<Long>, projectId: Long, status: ReviewStatus) =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val updates = photoIds.map { id ->
                val cur = reviewDao.getReviewByPhotoId(id) ?: ReviewEntity(photoId = id, projectId = projectId)
                cur.copy(status = status.name, reviewedAtMs = now)
            }
            reviewDao.upsertReviews(updates)
            projectDao.touchProject(projectId)
        }

    suspend fun setRating(photoId: Long, projectId: Long, rating: Int) = withContext(Dispatchers.IO) {
        val current = reviewDao.getReviewByPhotoId(photoId)
            ?: ReviewEntity(photoId = photoId, projectId = projectId)
        reviewDao.upsertReview(current.copy(rating = rating.coerceIn(0, 5), reviewedAtMs = System.currentTimeMillis()))
    }

    suspend fun toggleFavorite(photoId: Long, projectId: Long) = withContext(Dispatchers.IO) {
        val current = reviewDao.getReviewByPhotoId(photoId)
            ?: ReviewEntity(photoId = photoId, projectId = projectId)
        reviewDao.upsertReview(current.copy(isFavorite = !current.isFavorite, reviewedAtMs = System.currentTimeMillis()))
    }

    suspend fun toggleIssueTag(photoId: Long, projectId: Long, tag: IssueTag) = withContext(Dispatchers.IO) {
        val current = reviewDao.getReviewByPhotoId(photoId)
            ?: ReviewEntity(photoId = photoId, projectId = projectId)
        val set = current.issueTagsCsv.split(",").filter { it.isNotBlank() }.toMutableSet()
        if (!set.add(tag.code)) set.remove(tag.code)
        reviewDao.upsertReview(
            current.copy(issueTagsCsv = set.joinToString(","), reviewedAtMs = System.currentTimeMillis())
        )
    }

    suspend fun saveNote(photoId: Long, projectId: Long, content: String) = withContext(Dispatchers.IO) {
        val existing = noteDao.getLatestNoteForPhoto(photoId)
        if (existing != null) {
            noteDao.updateNote(existing.copy(content = content, updatedAtMs = System.currentTimeMillis()))
        } else if (content.isNotBlank()) {
            noteDao.insertNote(PhotoNoteEntity(photoId = photoId, projectId = projectId, content = content))
        }
    }

    suspend fun exportProjectCsvToCache(projectId: Long): File? = withContext(Dispatchers.IO) {
        val project = projectDao.getProjectById(projectId) ?: return@withContext null
        val photos = photoDao.getPhotosByProject(projectId)
        val reviews = reviewDao.getReviewsByProject(projectId)
        val groups = groupDao.getGroupsByProject(projectId)
        val notes = noteDao.getNotesByProject(projectId)
        val reviewMap = reviews.associateBy { it.photoId }
        val noteMap = notes.groupBy { it.photoId }.mapValues { (_, list) -> list.first().content }
        val details = photos.map { p -> PhotoWithDetails(p, reviewMap[p.id], noteMap[p.id] ?: "") }
        val stats = computeStats(projectId, photos, reviews, groups)
        val csv = CsvExporter.buildReportCsv(project, stats, groups, details)
        CsvExporter.writeReportToCache(context, project.name, csv)
    }
}
