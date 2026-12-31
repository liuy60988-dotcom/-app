package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import com.example.data.db.AnalysisStatus
import com.example.data.db.PhotoEmbeddingEntity
import com.example.data.db.PhotoEntity
import com.example.image.DecodeResult
import com.example.image.PhotoDecoder
import com.example.settings.AiMode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.tasks.await
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class SingleAnalysisResult(
    val updatedPhoto: PhotoEntity,
    val embedding: PhotoEmbeddingEntity?
)

/**
 * Fully offline on-device AI engine integrating ML Kit Face Detection
 * (bundled model, zero network) and local computer vision feature/quality extraction.
 */
class LocalAiEngine(private val context: Context) {

    fun analyzePhoto(
        photo: PhotoEntity,
        plan: ExecutionPlan
    ): SingleAnalysisResult = kotlinx.coroutines.runBlocking {
        analyzePhotoSuspend(photo, plan)
    }

    suspend fun analyzePhotoSuspend(
        photo: PhotoEntity,
        plan: ExecutionPlan
    ): SingleAnalysisResult {
        val uri = android.net.Uri.parse(photo.sourceUri)
        val decoded = PhotoDecoder.decodeSampledBitmap(
            context = context,
            uri = uri,
            maxDimensionPx = plan.targetResolutionPx,
            orientation = photo.orientation,
            isRawOrDng = photo.isRawOrDng
        )

        return when (decoded) {
            is DecodeResult.Error -> {
                SingleAnalysisResult(
                    updatedPhoto = photo.copy(
                        analysisStatus = AnalysisStatus.DECODE_ERROR.name,
                        analysisError = decoded.message
                    ),
                    embedding = null
                )
            }
            is DecodeResult.Success -> {
                val bitmap = decoded.bitmap
                try {
                    val faces = detectFacesOffline(bitmap, plan.effectiveMode)
                    val features = LocalCvFeatureExtractor.extract(bitmap, faces)
                    val sceneCsv = features.sceneProbabilities.entries
                        .joinToString(",") { "${it.key.name}:${"%.4f".format(it.value)}" }

                    val updatedPhoto = photo.copy(
                        analysisStatus = AnalysisStatus.DONE.name,
                        analysisError = null,
                        hasEmbeddedPreview = photo.hasEmbeddedPreview || decoded.usedEmbeddedPreview,
                        sceneType = features.sceneType.name,
                        sceneConfidence = features.sceneConfidence,
                        faceCount = faces.size,
                        overallQualityScore = features.quality.overallScore,
                        sharpnessScore = features.quality.sharpnessScore,
                        focusScore = features.quality.focusScore,
                        motionBlurScore = features.quality.motionBlurScore,
                        exposureScore = features.quality.exposureScore,
                        subjectCompletenessScore = features.quality.subjectCompletenessScore,
                        faceSharpnessScore = features.quality.faceSharpnessScore,
                        occlusionScore = features.quality.occlusionScore,
                        compositionScore = features.quality.compositionScore,
                        recommendationReason = features.quality.recommendationReason,
                        suggestedIssuesCsv = features.quality.suggestedIssues.joinToString(",") { it.code }
                    )

                    val embedding = PhotoEmbeddingEntity(
                        photoId = photo.id,
                        projectId = photo.projectId,
                        dHash = features.dHash,
                        pHash = features.pHash,
                        visualVector = LocalCvFeatureExtractor.floatArrayToBytes(features.visualVector),
                        faceSignatureVector = LocalCvFeatureExtractor.floatArrayToBytes(features.faceSignatureVector),
                        faceBoxesBlob = encodeFaceBoxes(faces),
                        avgFacePoseScore = features.avgFacePoseScore,
                        avgEyeOpenProb = features.avgEyeOpenProb,
                        avgSmileProb = features.avgSmileProb,
                        sceneProbabilitiesCsv = sceneCsv,
                        computedAtMs = System.currentTimeMillis(),
                        modelVersion = "mlkit-face-16.1.7+cv-v1-${plan.effectiveMode.name}"
                    )

                    SingleAnalysisResult(updatedPhoto, embedding)
                } catch (e: Exception) {
                    SingleAnalysisResult(
                        updatedPhoto = photo.copy(
                            analysisStatus = AnalysisStatus.DECODE_ERROR.name,
                            analysisError = "AI 分析失敗：${e.localizedMessage ?: e.javaClass.simpleName}"
                        ),
                        embedding = null
                    )
                } finally {
                    bitmap.recycle()
                }
            }
        }
    }

    private suspend fun detectFacesOffline(bitmap: Bitmap, mode: AiMode): List<DetectedFaceInfo> {
        val perfMode = if (mode == AiMode.HIGH_PRECISION) {
            FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE
        } else {
            FaceDetectorOptions.PERFORMANCE_MODE_FAST
        }
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(perfMode)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.06f)
            .build()

        return runCatching {
            val detector = FaceDetection.getClient(options)
            try {
                val inputImage = InputImage.fromBitmap(bitmap, 0)
                val faces = detector.process(inputImage).await()
                val w = bitmap.width.toFloat().coerceAtLeast(1f)
                val h = bitmap.height.toFloat().coerceAtLeast(1f)
                faces.map { face ->
                    val b = face.boundingBox
                    DetectedFaceInfo(
                        leftRatio = (b.left / w).coerceIn(0f, 1f),
                        topRatio = (b.top / h).coerceIn(0f, 1f),
                        rightRatio = (b.right / w).coerceIn(0f, 1f),
                        bottomRatio = (b.bottom / h).coerceIn(0f, 1f),
                        headEulerX = face.headEulerAngleX,
                        headEulerY = face.headEulerAngleY,
                        headEulerZ = face.headEulerAngleZ,
                        leftEyeOpenProb = face.leftEyeOpenProbability ?: -1f,
                        rightEyeOpenProb = face.rightEyeOpenProbability ?: -1f,
                        smilingProb = face.smilingProbability ?: -1f
                    )
                }
            } finally {
                detector.close()
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeFaceBoxes(faces: List<DetectedFaceInfo>): ByteArray {
        if (faces.isEmpty()) return ByteArray(0)
        val buf = ByteBuffer.allocate(faces.size * 4 * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (f in faces) {
            buf.putFloat(f.leftRatio)
            buf.putFloat(f.topRatio)
            buf.putFloat(f.rightRatio)
            buf.putFloat(f.bottomRatio)
        }
        return buf.array()
    }
}
