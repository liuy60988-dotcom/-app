package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.DeviceTelemetry
import com.example.ai.HardwareSnapshot
import com.example.data.db.AnalysisStatus
import com.example.data.db.IssueTag
import com.example.data.db.PhotoEntity
import com.example.data.db.PhotoGroupEntity
import com.example.data.db.PhotoNoteEntity
import com.example.data.db.PhotoReviewDatabase
import com.example.data.db.PhotoWithDetails
import com.example.data.db.ProjectEntity
import com.example.data.db.ProjectStats
import com.example.data.db.ReviewEntity
import com.example.data.db.ReviewStatus
import com.example.domain.CsvExporter
import com.example.domain.SelfTestBenchmark
import com.example.settings.AiMode
import com.example.settings.SimilarityWeights
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoReviewCoreTest {

    private lateinit var context: Context
    private lateinit var db: PhotoReviewDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PhotoReviewDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `app name matches AI Photo Review`() {
        assertEquals("AI Photo Review", context.getString(R.string.app_name))
    }

    @Test
    fun `room database persists project photo review and note`() = runBlocking {
        val pid = db.projectDao().insertProject(ProjectEntity(name = "運動會測試專案"))
        val gid = db.photoGroupDao().insertGroup(
            PhotoGroupEntity(projectId = pid, groupNumber = 1, label = "第 1 組")
        )
        val photoId = db.photoDao().insertPhoto(
            PhotoEntity(
                projectId = pid,
                groupId = gid,
                sourceUri = "content://test/1",
                fileName = "DSC_0001.JPG",
                contentHash = "hash_abc_123",
                analysisStatus = AnalysisStatus.DONE.name,
                overallQualityScore = 88.5f,
                sharpnessScore = 91f
            )
        )

        db.reviewDao().upsertReview(
            ReviewEntity(
                photoId = photoId,
                projectId = pid,
                status = ReviewStatus.APPROVED.name,
                rating = 5,
                isFavorite = true,
                issueTagsCsv = IssueTag.OUT_OF_FOCUS.code
            )
        )
        db.photoNoteDao().insertNote(
            PhotoNoteEntity(photoId = photoId, projectId = pid, content = "構圖極佳，優先輸出")
        )

        val storedHashes = db.photoDao().getContentHashesForProject(pid)
        assertTrue(storedHashes.contains("hash_abc_123"))

        val storedReview = db.reviewDao().getReviewByPhotoId(photoId)
        assertNotNull(storedReview)
        assertEquals(ReviewStatus.APPROVED.name, storedReview?.status)
        assertEquals(5, storedReview?.rating)
        assertTrue(storedReview?.isFavorite == true)

        val storedNote = db.photoNoteDao().getLatestNoteForPhoto(photoId)
        assertEquals("構圖極佳，優先輸出", storedNote?.content)
    }

    @Test
    fun `offline self test benchmark separates scenes and ranks sharp over blurry`() {
        val summary = SelfTestBenchmark.run(SimilarityWeights(), threshold = 0.60f)
        assertTrue("Expected at least 2 clusters formed, got ${summary.clustersFormed}", summary.clustersFormed >= 2)
        assertTrue("Expected sharp image to score higher sharpness than blurry", summary.sharpBeatBlurry)
        assertTrue("Expected balanced exposure to score higher than overexposed", summary.balancedBeatOverexposed)
        assertTrue("Expected grouping accuracy >= 80%, got ${summary.burstAccuracyPercent}", summary.burstAccuracyPercent >= 80f)
    }

    @Test
    fun `device telemetry throttles under severe thermal state and low memory`() {
        val hotLowMem = HardwareSnapshot(
            cpuCores = 4,
            availableMemoryMb = 450,
            totalMemoryMb = 4096,
            isLowMemory = true,
            batteryPercent = 12,
            isCharging = false,
            thermalStatusLabel = "臨界高溫",
            thermalLevel = 4,
            gpuSupported = false,
            activeBackend = "CPU 後備運算"
        )
        val plan = DeviceTelemetry.buildExecutionPlan(
            requestedMode = AiMode.HIGH_PRECISION,
            snapshot = hotLowMem,
            gpuPreferenceEnabled = true,
            thermalThrottlingEnabled = true
        )
        assertEquals(256, plan.targetResolutionPx)
        assertEquals(1, plan.maxConcurrency)
        assertTrue(plan.throttleDelayMs >= 600L)
        assertEquals(AiMode.FAST, plan.effectiveMode)
        assertEquals(false, plan.useGpuIfAvailable)
    }

    @Test
    fun `csv exporter produces utf8 bom report with approved and rejected lists`() {
        val proj = ProjectEntity(id = 1, name = "舞台攝影")
        val p1 = PhotoEntity(
            id = 1, projectId = 1, sourceUri = "content://1", fileName = "IMG_01.JPG",
            contentHash = "h1", analysisStatus = AnalysisStatus.DONE.name, overallQualityScore = 90f,
            sharpnessScore = 92f, isRecommendedBest = true, recommendationReason = "清晰度佳"
        )
        val p2 = PhotoEntity(
            id = 2, projectId = 1, sourceUri = "content://2", fileName = "IMG_02.JPG",
            contentHash = "h2", analysisStatus = AnalysisStatus.DONE.name, overallQualityScore = 40f
        )
        val details = listOf(
            PhotoWithDetails(p1, ReviewEntity(1, 1, ReviewStatus.APPROVED.name, 5, true, ""), "主視覺"),
            PhotoWithDetails(p2, ReviewEntity(2, 1, ReviewStatus.REJECTED.name, 1, false, IssueTag.OUT_OF_FOCUS.code), "失焦")
        )
        val stats = ProjectStats(
            projectId = 1, totalPhotos = 2, analyzedPhotos = 2,
            reviewedPhotos = 2, pendingReviewPhotos = 0, approvedPhotos = 1, rejectedPhotos = 1, favoritePhotos = 1
        )
        val csv = CsvExporter.buildReportCsv(proj, stats, emptyList(), details)
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("舞台攝影"))
        assertTrue(csv.contains("IMG_01.JPG"))
        assertTrue(csv.contains("通過照片清單 (1),IMG_01.JPG"))
        assertTrue(csv.contains("不通過照片清單 (1),IMG_02.JPG"))
        assertTrue(csv.contains("失焦"))
    }
}
