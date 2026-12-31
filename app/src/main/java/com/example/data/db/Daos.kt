package com.example.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY updatedAtMs DESC")
    fun observeAllProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    fun observeProjectById(projectId: Long): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    suspend fun getProjectById(projectId: Long): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProject(project: ProjectEntity): Long

    @Update
    suspend fun updateProject(project: ProjectEntity)

    @Query("UPDATE projects SET name = :name, updatedAtMs = :updatedAtMs WHERE id = :projectId")
    suspend fun renameProject(projectId: Long, name: String, updatedAtMs: Long = System.currentTimeMillis())

    @Query("UPDATE projects SET coverThumbPath = :coverPath, updatedAtMs = :updatedAtMs WHERE id = :projectId")
    suspend fun updateCover(projectId: Long, coverPath: String?, updatedAtMs: Long = System.currentTimeMillis())

    @Query("UPDATE projects SET updatedAtMs = :updatedAtMs WHERE id = :projectId")
    suspend fun touchProject(projectId: Long, updatedAtMs: Long = System.currentTimeMillis())

    @Delete
    suspend fun deleteProject(project: ProjectEntity)

    @Query("DELETE FROM projects WHERE id = :projectId")
    suspend fun deleteProjectById(projectId: Long)
}

@Dao
interface PhotoDao {
    @Query("SELECT * FROM photos WHERE projectId = :projectId ORDER BY COALESCE(capturedAtMs, importedAtMs) ASC, id ASC")
    fun observePhotosByProject(projectId: Long): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos WHERE projectId = :projectId ORDER BY COALESCE(capturedAtMs, importedAtMs) ASC, id ASC")
    suspend fun getPhotosByProject(projectId: Long): List<PhotoEntity>

    @Query("SELECT * FROM photos WHERE id = :photoId LIMIT 1")
    suspend fun getPhotoById(photoId: Long): PhotoEntity?

    @Query("SELECT * FROM photos WHERE groupId = :groupId ORDER BY overallQualityScore DESC, COALESCE(capturedAtMs, importedAtMs) ASC")
    suspend fun getPhotosByGroup(groupId: Long): List<PhotoEntity>

    @Query("SELECT contentHash FROM photos WHERE projectId = :projectId")
    suspend fun getContentHashesForProject(projectId: Long): List<String>

    @Query("SELECT * FROM photos WHERE projectId = :projectId AND analysisStatus IN ('PENDING', 'ANALYZING') ORDER BY id ASC")
    suspend fun getPendingAnalysisPhotos(projectId: Long): List<PhotoEntity>

    @Query("SELECT COUNT(*) FROM photos WHERE projectId = :projectId")
    suspend fun countPhotos(projectId: Long): Int

    @Query("SELECT COUNT(*) FROM photos WHERE projectId = :projectId AND analysisStatus = 'DONE'")
    suspend fun countAnalyzed(projectId: Long): Int

    @Query("SELECT COUNT(*) FROM photos WHERE projectId = :projectId AND analysisStatus = 'DECODE_ERROR'")
    suspend fun countDecodeErrors(projectId: Long): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPhoto(photo: PhotoEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPhotos(photos: List<PhotoEntity>): List<Long>

    @Update
    suspend fun updatePhoto(photo: PhotoEntity)

    @Query("UPDATE photos SET groupId = :groupId, similarityToGroup = :similarity WHERE id = :photoId")
    suspend fun updatePhotoGroup(photoId: Long, groupId: Long?, similarity: Float = 0f)

    @Query("UPDATE photos SET groupId = :newGroupId WHERE groupId = :oldGroupId")
    suspend fun moveGroupPhotos(oldGroupId: Long, newGroupId: Long)

    @Query("UPDATE photos SET isRecommendedBest = 0 WHERE projectId = :projectId")
    suspend fun clearBestFlagsForProject(projectId: Long)

    @Query("UPDATE photos SET isRecommendedBest = 1 WHERE id = :photoId")
    suspend fun markBestPhoto(photoId: Long)

    @Query("UPDATE photos SET analysisStatus = :status, analysisError = :error WHERE id = :photoId")
    suspend fun updateAnalysisStatus(photoId: Long, status: String, error: String? = null)

    @Query("SELECT COUNT(*) FROM photos")
    fun observeTotalPhotoCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM photos p LEFT JOIN reviews r ON p.id = r.photoId WHERE r.status IS NULL OR r.status = 'PENDING'")
    fun observeGlobalPendingReviewCount(): Flow<Int>

    @Query("DELETE FROM photos WHERE id = :photoId")
    suspend fun deletePhotoById(photoId: Long)
}

@Dao
interface PhotoGroupDao {
    @Query("SELECT * FROM photo_groups WHERE projectId = :projectId ORDER BY isUnassigned ASC, groupNumber ASC")
    fun observeGroupsByProject(projectId: Long): Flow<List<PhotoGroupEntity>>

    @Query("SELECT * FROM photo_groups WHERE projectId = :projectId ORDER BY isUnassigned ASC, groupNumber ASC")
    suspend fun getGroupsByProject(projectId: Long): List<PhotoGroupEntity>

    @Query("SELECT * FROM photo_groups WHERE id = :groupId LIMIT 1")
    suspend fun getGroupById(groupId: Long): PhotoGroupEntity?

    @Query("SELECT * FROM photo_groups WHERE projectId = :projectId AND isUnassigned = 1 LIMIT 1")
    suspend fun getUnassignedGroup(projectId: Long): PhotoGroupEntity?

    @Query("SELECT COALESCE(MAX(groupNumber), 0) FROM photo_groups WHERE projectId = :projectId AND isUnassigned = 0")
    suspend fun getMaxGroupNumber(projectId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroup(group: PhotoGroupEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroups(groups: List<PhotoGroupEntity>): List<Long>

    @Update
    suspend fun updateGroup(group: PhotoGroupEntity)

    @Query("DELETE FROM photo_groups WHERE id = :groupId")
    suspend fun deleteGroupById(groupId: Long)

    @Query("DELETE FROM photo_groups WHERE projectId = :projectId")
    suspend fun deleteAllGroupsForProject(projectId: Long)

    @Query("SELECT COUNT(*) FROM photo_groups WHERE projectId = :projectId AND isUnassigned = 0")
    suspend fun countRealGroups(projectId: Long): Int
}

@Dao
interface PhotoEmbeddingDao {
    @Query("SELECT * FROM photo_embeddings WHERE projectId = :projectId")
    suspend fun getEmbeddingsByProject(projectId: Long): List<PhotoEmbeddingEntity>

    @Query("SELECT * FROM photo_embeddings WHERE photoId = :photoId LIMIT 1")
    suspend fun getEmbeddingByPhotoId(photoId: Long): PhotoEmbeddingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEmbedding(embedding: PhotoEmbeddingEntity)

    @Query("DELETE FROM photo_embeddings WHERE projectId = :projectId")
    suspend fun deleteByProject(projectId: Long)
}

@Dao
interface ReviewDao {
    @Query("SELECT * FROM reviews WHERE projectId = :projectId")
    fun observeReviewsByProject(projectId: Long): Flow<List<ReviewEntity>>

    @Query("SELECT * FROM reviews WHERE projectId = :projectId")
    suspend fun getReviewsByProject(projectId: Long): List<ReviewEntity>

    @Query("SELECT * FROM reviews WHERE photoId = :photoId LIMIT 1")
    suspend fun getReviewByPhotoId(photoId: Long): ReviewEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReview(review: ReviewEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReviews(reviews: List<ReviewEntity>)

    @Query("""
        SELECT r.photoId, r.projectId, pr.name AS projectName, ph.fileName, ph.thumbnailPath,
               r.status, r.rating, r.isFavorite, r.reviewedAtMs
        FROM reviews r
        INNER JOIN photos ph ON ph.id = r.photoId
        INNER JOIN projects pr ON pr.id = r.projectId
        WHERE r.status != 'PENDING' OR r.rating > 0 OR r.isFavorite = 1
        ORDER BY r.reviewedAtMs DESC
        LIMIT :limit
    """)
    fun observeRecentReviewRows(limit: Int = 15): Flow<List<RecentReviewRow>>
}

data class RecentReviewRow(
    val photoId: Long,
    val projectId: Long,
    val projectName: String,
    val fileName: String,
    val thumbnailPath: String?,
    val status: String,
    val rating: Int,
    val isFavorite: Boolean,
    val reviewedAtMs: Long
)

@Dao
interface PhotoNoteDao {
    @Query("SELECT * FROM photo_notes WHERE projectId = :projectId ORDER BY updatedAtMs DESC")
    fun observeNotesByProject(projectId: Long): Flow<List<PhotoNoteEntity>>

    @Query("SELECT * FROM photo_notes WHERE photoId = :photoId ORDER BY updatedAtMs DESC LIMIT 1")
    suspend fun getLatestNoteForPhoto(photoId: Long): PhotoNoteEntity?

    @Query("SELECT * FROM photo_notes WHERE projectId = :projectId")
    suspend fun getNotesByProject(projectId: Long): List<PhotoNoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNote(note: PhotoNoteEntity): Long

    @Update
    suspend fun updateNote(note: PhotoNoteEntity)

    @Query("DELETE FROM photo_notes WHERE photoId = :photoId")
    suspend fun deleteNotesForPhoto(photoId: Long)
}

@Dao
interface AnalysisTaskDao {
    @Query("SELECT * FROM analysis_tasks WHERE projectId = :projectId ORDER BY updatedAtMs DESC LIMIT 1")
    fun observeLatestTaskForProject(projectId: Long): Flow<AnalysisTaskEntity?>

    @Query("SELECT * FROM analysis_tasks ORDER BY updatedAtMs DESC LIMIT 1")
    fun observeLatestTaskGlobal(): Flow<AnalysisTaskEntity?>

    @Query("SELECT * FROM analysis_tasks WHERE projectId = :projectId ORDER BY updatedAtMs DESC LIMIT 1")
    suspend fun getLatestTaskForProject(projectId: Long): AnalysisTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: AnalysisTaskEntity): Long

    @Update
    suspend fun updateTask(task: AnalysisTaskEntity)

    @Query("UPDATE analysis_tasks SET state = :state, updatedAtMs = :updatedAtMs, message = :message WHERE id = :taskId")
    suspend fun updateTaskState(
        taskId: Long,
        state: String,
        message: String = "",
        updatedAtMs: Long = System.currentTimeMillis()
    )
}
