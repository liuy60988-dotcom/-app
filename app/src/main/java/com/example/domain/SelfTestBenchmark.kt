package com.example.domain

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.ai.LocalCvFeatureExtractor
import com.example.data.db.AnalysisStatus
import com.example.data.db.PhotoEmbeddingEntity
import com.example.data.db.PhotoEntity
import com.example.settings.SimilarityWeights

data class BenchmarkSummary(
    val totalTestPhotos: Int,
    val clustersFormed: Int,
    val unassignedCount: Int,
    val burstAccuracyPercent: Float,
    val sharpBeatBlurry: Boolean,
    val balancedBeatOverexposed: Boolean,
    val elapsedMs: Long,
    val reportLines: List<String>
)

/**
 * Explicit on-device diagnostic benchmark that runs the real LocalCvFeatureExtractor
 * and GroupingEngine against procedurally drawn test bitmaps (never mixed into user projects).
 */
object SelfTestBenchmark {

    fun run(weights: SimilarityWeights = SimilarityWeights(), threshold: Float = 0.62f): BenchmarkSummary {
        val start = System.currentTimeMillis()
        val now = 1_700_000_000_000L

        val specs = listOf(
            // Group A: 4 green sports-field burst frames
            TestSpec(1L, "sports_1.bmp", now, drawSportsField(sharp = true, shiftX = 0f)),
            TestSpec(2L, "sports_2.bmp", now + 1000L, drawSportsField(sharp = true, shiftX = 6f)),
            TestSpec(3L, "sports_3.bmp", now + 2000L, drawSportsField(sharp = false, shiftX = 4f)),
            TestSpec(4L, "sports_4.bmp", now + 3000L, drawSportsField(sharp = true, shiftX = -5f)),
            // Group B: 3 dark spotlight stage frames
            TestSpec(5L, "stage_1.bmp", now + 600_000L, drawStageSpotlight(overexposed = false, shiftX = 0f)),
            TestSpec(6L, "stage_2.bmp", now + 602_000L, drawStageSpotlight(overexposed = false, shiftX = 8f)),
            TestSpec(7L, "stage_3.bmp", now + 603_500L, drawStageSpotlight(overexposed = true, shiftX = 2f)),
            // Distinct singleton: warm indoor wall
            TestSpec(8L, "indoor_single.bmp", now + 1_800_000L, drawIndoorSingleton())
        )

        val photos = mutableListOf<PhotoEntity>()
        val embeddings = mutableMapOf<Long, PhotoEmbeddingEntity>()

        for (s in specs) {
            val feat = LocalCvFeatureExtractor.extract(s.bitmap, emptyList())
            val sceneCsv = feat.sceneProbabilities.entries.joinToString(",") { "${it.key.name}:${"%.4f".format(it.value)}" }
            photos += PhotoEntity(
                id = s.id,
                projectId = -1L,
                sourceUri = "benchmark://${s.name}",
                fileName = s.name,
                contentHash = "bench_${s.id}",
                capturedAtMs = s.timestampMs,
                analysisStatus = AnalysisStatus.DONE.name,
                sceneType = feat.sceneType.name,
                sceneConfidence = feat.sceneConfidence,
                overallQualityScore = feat.quality.overallScore,
                sharpnessScore = feat.quality.sharpnessScore,
                exposureScore = feat.quality.exposureScore
            )
            embeddings[s.id] = PhotoEmbeddingEntity(
                photoId = s.id,
                projectId = -1L,
                dHash = feat.dHash,
                pHash = feat.pHash,
                visualVector = LocalCvFeatureExtractor.floatArrayToBytes(feat.visualVector),
                faceSignatureVector = LocalCvFeatureExtractor.floatArrayToBytes(feat.faceSignatureVector),
                sceneProbabilitiesCsv = sceneCsv
            )
            s.bitmap.recycle()
        }

        val result = GroupingEngine.clusterPhotos(-1L, photos, embeddings, weights, threshold)
        val sportsSharp = photos.first { it.id == 1L }.sharpnessScore
        val sportsBlurry = photos.first { it.id == 3L }.sharpnessScore
        val stageBalanced = photos.first { it.id == 5L }.exposureScore
        val stageOver = photos.first { it.id == 7L }.exposureScore

        val realGroups = result.groups.filter { !it.isUnassigned }
        val unassigned = result.photoAssignments.count { ( _, pair) -> result.groups[pair.first].isUnassigned }

        // Check if sports(1..4) stay together and separate from stage(5..7)
        val sportsGroupIdx = result.photoAssignments[1L]?.first
        val stageGroupIdx = result.photoAssignments[5L]?.first
        var correctPairs = 0
        val checks = listOf(
            (result.photoAssignments[2L]?.first == sportsGroupIdx),
            (result.photoAssignments[4L]?.first == sportsGroupIdx),
            (result.photoAssignments[6L]?.first == stageGroupIdx),
            (sportsGroupIdx != null && stageGroupIdx != null && sportsGroupIdx != stageGroupIdx),
            (result.photoAssignments[8L]?.first != sportsGroupIdx && result.photoAssignments[8L]?.first != stageGroupIdx)
        )
        checks.forEach { if (it) correctPairs++ }
        val accuracy = (correctPairs.toFloat() / checks.size) * 100f
        val elapsed = System.currentTimeMillis() - start

        val lines = listOf(
            "測試影像：${specs.size} 張（球場連拍 4、舞台連拍 3、室內單張 1）",
            "形成群組：${realGroups.size} 組，待分類區：$unassigned 張",
            "球場清晰度：銳利 ${"%.1f".format(sportsSharp)} vs 模糊 ${"%.1f".format(sportsBlurry)}",
            "舞台曝光分：均衡 ${"%.1f".format(stageBalanced)} vs 過曝 ${"%.1f".format(stageOver)}",
            "場景隔離與連拍分組準確率：${"%.0f".format(accuracy)}%（耗時 ${elapsed}ms）"
        )

        return BenchmarkSummary(
            totalTestPhotos = specs.size,
            clustersFormed = realGroups.size,
            unassignedCount = unassigned,
            burstAccuracyPercent = accuracy,
            sharpBeatBlurry = sportsSharp > sportsBlurry,
            balancedBeatOverexposed = stageBalanced > stageOver,
            elapsedMs = elapsed,
            reportLines = lines
        )
    }

    private data class TestSpec(val id: Long, val name: String, val timestampMs: Long, val bitmap: Bitmap)

    private fun drawSportsField(sharp: Boolean, shiftX: Float): Bitmap {
        val bmp = Bitmap.createBitmap(240, 180, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        // Sky
        paint.color = Color.rgb(105, 165, 235)
        c.drawRect(0f, 0f, 240f, 70f, paint)
        // Turf field
        paint.color = Color.rgb(42, 138, 56)
        c.drawRect(0f, 70f, 240f, 180f, paint)
        // Crisp field lines
        paint.color = Color.WHITE
        paint.strokeWidth = 3f
        c.drawLine(0f, 120f, 240f, 120f, paint)
        c.drawLine(120f + shiftX, 70f, 120f + shiftX, 180f, paint)
        // Player silhouette / jersey detail
        paint.color = Color.rgb(220, 40, 40)
        c.drawRect(102f + shiftX, 85f, 138f + shiftX, 145f, paint)
        paint.color = Color.WHITE
        for (i in 0..8) {
            c.drawCircle(20f + i * 24f, 145f + (i % 2) * 14f, 2.5f, paint)
        }
        if (sharp) return bmp

        // True low-pass box blur to simulate optical defocus / shake
        val down = Bitmap.createScaledBitmap(bmp, 40, 30, true)
        val blurred = Bitmap.createScaledBitmap(down, 240, 180, true)
        down.recycle()
        bmp.recycle()
        return blurred
    }

    private fun drawStageSpotlight(overexposed: Boolean, shiftX: Float): Bitmap {
        val bmp = Bitmap.createBitmap(240, 180, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (overexposed) {
            c.drawColor(Color.rgb(248, 248, 245))
            paint.color = Color.WHITE
            c.drawCircle(120f + shiftX, 85f, 80f, paint)
            return bmp
        }
        c.drawColor(Color.rgb(18, 16, 28))
        paint.color = Color.rgb(255, 220, 120)
        c.drawCircle(120f + shiftX, 75f, 38f, paint)
        paint.color = Color.rgb(160, 40, 210)
        c.drawRect(20f, 110f, 90f, 165f, paint)
        c.drawRect(150f, 110f, 220f, 165f, paint)
        paint.color = Color.rgb(255, 255, 255)
        for (i in 0..5) {
            c.drawRect(40f + i * 30f, 130f, 44f + i * 30f, 155f, paint)
        }
        return bmp
    }

    private fun drawIndoorSingleton(): Bitmap {
        val bmp = Bitmap.createBitmap(240, 180, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(198, 178, 148))
        val paint = Paint()
        paint.color = Color.rgb(122, 92, 68)
        c.drawRect(20f, 120f, 220f, 175f, paint)
        paint.color = Color.rgb(155, 138, 120)
        c.drawRect(60f, 25f, 180f, 95f, paint)
        return bmp
    }
}
