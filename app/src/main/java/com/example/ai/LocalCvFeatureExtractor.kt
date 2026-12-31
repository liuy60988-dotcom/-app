package com.example.ai

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.example.data.db.IssueTag
import com.example.data.db.SceneType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.PI
import kotlin.math.sqrt

data class DetectedFaceInfo(
    val leftRatio: Float,
    val topRatio: Float,
    val rightRatio: Float,
    val bottomRatio: Float,
    val headEulerX: Float,
    val headEulerY: Float,
    val headEulerZ: Float,
    val leftEyeOpenProb: Float,
    val rightEyeOpenProb: Float,
    val smilingProb: Float
)

data class QualityAnalysis(
    val overallScore: Float,
    val sharpnessScore: Float,
    val focusScore: Float,
    val motionBlurScore: Float,
    val exposureScore: Float,
    val subjectCompletenessScore: Float,
    val faceSharpnessScore: Float,
    val occlusionScore: Float,
    val compositionScore: Float,
    val recommendationReason: String,
    val suggestedIssues: List<IssueTag>
)

data class ExtractedFeatures(
    val dHash: Long,
    val pHash: Long,
    val visualVector: FloatArray,
    val faceSignatureVector: FloatArray,
    val sceneType: SceneType,
    val sceneConfidence: Float,
    val sceneProbabilities: Map<SceneType, Float>,
    val quality: QualityAnalysis,
    val avgFacePoseScore: Float,
    val avgEyeOpenProb: Float,
    val avgSmileProb: Float
)

object LocalCvFeatureExtractor {

    /**
     * Full on-device pixel analysis pipeline extracting perceptual hashes,
     * 128-dim visual feature vector, anonymous face appearance vector,
     * scene classification probabilities, and 8 objective quality scores.
     */
    fun extract(bitmap: Bitmap, faces: List<DetectedFaceInfo>): ExtractedFeatures {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val luma = FloatArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = 0.299f * r + 0.587f * g + 0.114f * b
        }

        val dHash = computeDHash(pixels, w, h)
        val pHash = computePHash(pixels, w, h)
        val visualVector = computeVisualEmbedding128(pixels, luma, w, h)
        val faceSig = computeAnonymousFaceSignature(pixels, w, h, faces)
        val sceneProbs = classifyScene(pixels, luma, w, h, faces)
        val topEntry = sceneProbs.maxByOrNull { it.value }
        val topSceneType = topEntry?.key ?: SceneType.GENERAL
        val topSceneConfidence = topEntry?.value ?: 0.5f
        val quality = analyzeQuality(pixels, luma, w, h, faces)

        val validEyes = faces.mapNotNull {
            when {
                it.leftEyeOpenProb >= 0f && it.rightEyeOpenProb >= 0f ->
                    (it.leftEyeOpenProb + it.rightEyeOpenProb) * 0.5f
                it.leftEyeOpenProb >= 0f -> it.leftEyeOpenProb
                it.rightEyeOpenProb >= 0f -> it.rightEyeOpenProb
                else -> null
            }
        }
        val avgEye = if (validEyes.isNotEmpty()) validEyes.average().toFloat() else -1f

        val validSmiles = faces.map { it.smilingProb }.filter { it >= 0f }
        val avgSmile = if (validSmiles.isNotEmpty()) validSmiles.average().toFloat() else -1f

        val avgPose = if (faces.isNotEmpty()) {
            faces.map {
                val penalty = (abs(it.headEulerY) / 45f + abs(it.headEulerZ) / 30f + abs(it.headEulerX) / 45f) / 3f
                (1f - penalty).coerceIn(0f, 1f)
            }.average().toFloat()
        } else 0f

        return ExtractedFeatures(
            dHash = dHash,
            pHash = pHash,
            visualVector = visualVector,
            faceSignatureVector = faceSig,
            sceneType = topSceneType,
            sceneConfidence = topSceneConfidence,
            sceneProbabilities = sceneProbs,
            quality = quality,
            avgFacePoseScore = avgPose,
            avgEyeOpenProb = avgEye,
            avgSmileProb = avgSmile
        )
    }

    /** 64-bit difference hash (dHash) using a 9x8 downsampled luminance grid. */
    fun computeDHash(pixels: IntArray, w: Int, h: Int): Long {
        val grid = FloatArray(9 * 8)
        for (gy in 0 until 8) {
            for (gx in 0 until 9) {
                val sx = ((gx + 0.5f) * w / 9f).toInt().coerceIn(0, w - 1)
                val sy = ((gy + 0.5f) * h / 8f).toInt().coerceIn(0, h - 1)
                grid[gy * 9 + gx] = sampleBoxLuma(pixels, w, h, sx, sy, max(1, w / 18), max(1, h / 16))
            }
        }
        var hash = 0L
        var bit = 0
        for (gy in 0 until 8) {
            for (gx in 0 until 8) {
                if (grid[gy * 9 + gx] < grid[gy * 9 + gx + 1]) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        return hash
    }

    /** 64-bit perceptual hash (pHash) via 8x8 DCT on a 16x16 downsampled luminance matrix. */
    fun computePHash(pixels: IntArray, w: Int, h: Int): Long {
        val n = 16
        val mat = FloatArray(n * n)
        for (y in 0 until n) {
            for (x in 0 until n) {
                val sx = ((x + 0.5f) * w / n).toInt().coerceIn(0, w - 1)
                val sy = ((y + 0.5f) * h / n).toInt().coerceIn(0, h - 1)
                mat[y * n + x] = sampleBoxLuma(pixels, w, h, sx, sy, max(1, w / (n * 2)), max(1, h / (n * 2)))
            }
        }
        val dct = FloatArray(64)
        for (v in 0 until 8) {
            for (u in 0 until 8) {
                var sum = 0.0
                for (y in 0 until n) {
                    val cy = cos((2.0 * y + 1.0) * v * PI / (2.0 * n))
                    for (x in 0 until n) {
                        val cx = cos((2.0 * x + 1.0) * u * PI / (2.0 * n))
                        sum += mat[y * n + x] * cx * cy
                    }
                }
                dct[v * 8 + u] = sum.toFloat()
            }
        }
        val acValues = dct.drop(1).sorted()
        val median = acValues[acValues.size / 2]
        var hash = 0L
        for (i in 0 until 64) {
            if (dct[i] > median) hash = hash or (1L shl i)
        }
        return hash
    }

    /**
     * 128-dimensional L2-normalized visual descriptor:
     * - 72 dims: 3x3 spatial color blocks (mean R, G, B, Luma, chromaRG, chromaBY, varR, varL)
     * - 32 dims: global HSV hue (16 bins) + saturation (8 bins) + value (8 bins)
     * - 16 dims: 4x4 grid edge magnitude density (composition structure)
     * - 8 dims: edge orientation histogram (0..180 deg in 8 bins)
     */
    private fun computeVisualEmbedding128(pixels: IntArray, luma: FloatArray, w: Int, h: Int): FloatArray {
        val vec = FloatArray(128)
        var offset = 0

        // 1. 3x3 spatial color & variance (72 dims)
        for (gy in 0 until 3) {
            val y0 = gy * h / 3
            val y1 = ((gy + 1) * h / 3).coerceAtMost(h)
            for (gx in 0 until 3) {
                val x0 = gx * w / 3
                val x1 = ((gx + 1) * w / 3).coerceAtMost(w)
                var sumR = 0f; var sumG = 0f; var sumB = 0f; var sumL = 0f
                var sumL2 = 0f; var count = 0
                val step = max(1, min(x1 - x0, y1 - y0) / 16)
                var y = y0
                while (y < y1) {
                    var x = x0
                    while (x < x1) {
                        val idx = y * w + x
                        val c = pixels[idx]
                        val r = ((c shr 16) and 0xFF) / 255f
                        val g = ((c shr 8) and 0xFF) / 255f
                        val b = (c and 0xFF) / 255f
                        val l = luma[idx] / 255f
                        sumR += r; sumG += g; sumB += b; sumL += l; sumL2 += l * l
                        count++
                        x += step
                    }
                    y += step
                }
                val inv = if (count > 0) 1f / count else 0f
                val mR = sumR * inv; val mG = sumG * inv; val mB = sumB * inv; val mL = sumL * inv
                val varL = (sumL2 * inv - mL * mL).coerceAtLeast(0f)
                vec[offset++] = mR
                vec[offset++] = mG
                vec[offset++] = mB
                vec[offset++] = mL
                vec[offset++] = (mR - mG) * 0.5f + 0.5f
                vec[offset++] = (mB - 0.5f * (mR + mG)) * 0.5f + 0.5f
                vec[offset++] = sqrt(varL)
                vec[offset++] = (mR + mG - 2f * mB).coerceIn(-1f, 1f) * 0.5f + 0.5f
            }
        }

        // 2. Global HSV histogram (32 dims: 16 hue, 8 sat, 8 val)
        val hsv = FloatArray(3)
        val sampleStep = max(1, min(w, h) / 64)
        var hsvCount = 0f
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                Color.colorToHSV(pixels[y * w + x], hsv)
                val hBin = ((hsv[0] / 360f) * 16f).toInt().coerceIn(0, 15)
                val sBin = (hsv[1] * 8f).toInt().coerceIn(0, 7)
                val vBin = (hsv[2] * 8f).toInt().coerceIn(0, 7)
                vec[72 + hBin] += 1f
                vec[88 + sBin] += 1f
                vec[96 + vBin] += 1f
                hsvCount += 1f
                x += sampleStep
            }
            y += sampleStep
        }
        if (hsvCount > 0f) {
            for (i in 72 until 104) vec[i] /= hsvCount
        }

        // 3. 4x4 grid edge energy (16 dims) & 8-bin gradient orientation (8 dims)
        val edgeStep = max(1, min(w, h) / 48)
        val gridCounts = FloatArray(16)
        var orientTotal = 0f
        y = 1
        while (y < h - 1) {
            var x = 1
            while (x < w - 1) {
                val gxVal = luma[y * w + (x + 1)] - luma[y * w + (x - 1)]
                val gyVal = luma[(y + 1) * w + x] - luma[(y - 1) * w + x]
                val mag = sqrt(gxVal * gxVal + gyVal * gyVal) / 360f
                val cell = (y * 4 / h).coerceIn(0, 3) * 4 + (x * 4 / w).coerceIn(0, 3)
                vec[104 + cell] += mag
                gridCounts[cell] += 1f
                if (mag > 0.04f) {
                    var angle = Math.toDegrees(kotlin.math.atan2(gyVal.toDouble(), gxVal.toDouble())).toFloat()
                    if (angle < 0f) angle += 180f
                    val oBin = ((angle / 180f) * 8f).toInt().coerceIn(0, 7)
                    vec[120 + oBin] += mag
                    orientTotal += mag
                }
                x += edgeStep
            }
            y += edgeStep
        }
        for (i in 0 until 16) {
            if (gridCounts[i] > 0f) vec[104 + i] /= gridCounts[i]
        }
        if (orientTotal > 0f) {
            for (i in 120 until 128) vec[i] /= orientTotal
        }

        return l2Normalize(vec)
    }

    /**
     * Anonymous appearance signature (32 dims) derived from the primary detected face
     * and its upper-torso clothing region. Used strictly for photo clustering without
     * inferring names or storing real-world identities.
     */
    private fun computeAnonymousFaceSignature(
        pixels: IntArray,
        w: Int,
        h: Int,
        faces: List<DetectedFaceInfo>
    ): FloatArray {
        val vec = FloatArray(32)
        if (faces.isEmpty()) return vec
        // Select largest face as primary anchor
        val main = faces.maxByOrNull { (it.rightRatio - it.leftRatio) * (it.bottomRatio - it.topRatio) }
            ?: return vec
        val fL = (main.leftRatio * w).toInt().coerceIn(0, w - 1)
        val fR = (main.rightRatio * w).toInt().coerceIn(fL + 1, w)
        val fT = (main.topRatio * h).toInt().coerceIn(0, h - 1)
        val fB = (main.bottomRatio * h).toInt().coerceIn(fT + 1, h)
        val fW = (fR - fL).coerceAtLeast(1)
        val fH = (fB - fT).coerceAtLeast(1)

        // Face 2x2 color means (12 dims) + skin tone chromaticity
        var idxOut = 0
        for (qy in 0 until 2) {
            for (qx in 0 until 2) {
                val x0 = fL + qx * fW / 2
                val x1 = (fL + (qx + 1) * fW / 2).coerceAtMost(w)
                val y0 = fT + qy * fH / 2
                val y1 = (fT + (qy + 1) * fH / 2).coerceAtMost(h)
                val mean = regionMeanRgb(pixels, w, x0, y0, x1, y1)
                vec[idxOut++] = mean[0]
                vec[idxOut++] = mean[1]
                vec[idxOut++] = mean[2]
            }
        }

        // Hair/top region above face (4 dims)
        val hairMean = regionMeanRgb(pixels, w, fL, (fT - (fH * 0.45f).toInt()).coerceAtLeast(0), fR, fT.coerceAtLeast(1))
        vec[idxOut++] = hairMean[0]; vec[idxOut++] = hairMean[1]; vec[idxOut++] = hairMean[2]
        vec[idxOut++] = (hairMean[0] * 0.299f + hairMean[1] * 0.587f + hairMean[2] * 0.114f)

        // Upper torso clothing region below face (12 dims: left/center/right + overall HSV)
        val torsoT = fB.coerceAtMost(h - 1)
        val torsoB = (fB + (fH * 1.4f).toInt()).coerceAtMost(h)
        val torsoL = (fL - (fW * 0.4f).toInt()).coerceAtLeast(0)
        val torsoR = (fR + (fW * 0.4f).toInt()).coerceAtMost(w)
        if (torsoB > torsoT && torsoR > torsoL) {
            val tW = torsoR - torsoL
            for (col in 0 until 3) {
                val m = regionMeanRgb(pixels, w, torsoL + col * tW / 3, torsoT, torsoL + (col + 1) * tW / 3, torsoB)
                vec[idxOut++] = m[0]; vec[idxOut++] = m[1]; vec[idxOut++] = m[2]
            }
            val center = regionMeanRgb(pixels, w, torsoL, torsoT, torsoR, torsoB)
            val hsv = FloatArray(3)
            Color.RGBToHSV((center[0] * 255).toInt(), (center[1] * 255).toInt(), (center[2] * 255).toInt(), hsv)
            vec[idxOut++] = hsv[0] / 360f
            vec[idxOut++] = hsv[1]
            vec[idxOut++] = hsv[2]
        } else {
            idxOut += 12
        }

        // Geometric proportions (4 dims)
        vec[28] = (fW.toFloat() / fH).coerceIn(0f, 2f) / 2f
        vec[29] = (main.rightRatio - main.leftRatio).coerceIn(0f, 1f)
        vec[30] = (main.bottomRatio - main.topRatio).coerceIn(0f, 1f)
        vec[31] = ((faces.size.coerceAtMost(10)) / 10f)

        return l2Normalize(vec)
    }

    /**
     * Multi-cue local scene classifier covering Sports Field, Stage, Indoor,
     * Outdoor, Crowd, Event, Portrait, and General.
     */
    private fun classifyScene(
        pixels: IntArray,
        luma: FloatArray,
        w: Int,
        h: Int,
        faces: List<DetectedFaceInfo>
    ): Map<SceneType, Float> {
        var greenTurf = 0f
        var skyBlue = 0f
        var warmTone = 0f
        var darkPixels = 0f
        var brightSpot = 0f
        var neutralPixels = 0f
        var highSatPixels = 0f
        var total = 0f
        val hsv = FloatArray(3)
        val step = max(1, min(w, h) / 56)

        var y = 0
        while (y < h) {
            val yNorm = y.toFloat() / h
            var x = 0
            while (x < w) {
                val c = pixels[y * w + x]
                val l = luma[y * w + x] / 255f
                Color.colorToHSV(c, hsv)
                val hue = hsv[0]
                val sat = hsv[1]
                val v = hsv[2]

                if (hue in 68f..162f && sat > 0.20f && v in 0.14f..0.85f) {
                    greenTurf += if (yNorm > 0.35f) 1.3f else 0.7f
                }
                if (yNorm < 0.48f && hue in 185f..245f && sat > 0.18f && v > 0.40f) {
                    skyBlue += 1f
                }
                if (hue in 12f..52f && sat > 0.18f && v > 0.25f) warmTone += 1f
                if (l < 0.18f) darkPixels += 1f
                if (l > 0.86f) brightSpot += 1f
                if (sat < 0.18f) neutralPixels += 1f
                if (sat > 0.55f) highSatPixels += 1f
                total += 1f
                x += step
            }
            y += step
        }
        val inv = if (total > 0f) 1f / total else 1f
        val greenRatio = greenTurf * inv
        val skyRatio = skyBlue * inv
        val warmRatio = warmTone * inv
        val darkRatio = darkPixels * inv
        val spotRatio = brightSpot * inv
        val neutralRatio = neutralPixels * inv
        val highSatRatio = highSatPixels * inv

        val largestFaceArea = faces.maxOfOrNull {
            (it.rightRatio - it.leftRatio) * (it.bottomRatio - it.topRatio)
        } ?: 0f

        val scores = linkedMapOf<SceneType, Float>()
        scores[SceneType.SPORTS_FIELD] = ((greenRatio * 2.4f) + (if (skyRatio > 0.1f) 0.15f else 0f) + (if (faces.size in 1..15) 0.10f else 0f)).coerceIn(0.05f, 0.98f)
        scores[SceneType.STAGE] = ((darkRatio * 1.15f) + (spotRatio * 2.2f) + (highSatRatio * 0.65f)).coerceIn(0.05f, 0.98f)
        scores[SceneType.OUTDOOR] = ((skyRatio * 1.8f) + (greenRatio * 0.9f) + (if (darkRatio < 0.15f) 0.18f else 0f)).coerceIn(0.05f, 0.95f)
        scores[SceneType.CROWD] = ((faces.size / 6f).coerceAtMost(0.75f) + (if (faces.size >= 4) 0.30f else 0f) + highSatRatio * 0.25f).coerceIn(0.05f, 0.98f)
        scores[SceneType.PORTRAIT] = (if (faces.size in 1..2 && largestFaceArea > 0.045f) 0.55f + largestFaceArea * 2.5f else largestFaceArea * 1.5f).coerceIn(0.05f, 0.98f)
        scores[SceneType.EVENT] = ((if (faces.size in 2..6) 0.35f else 0.1f) + warmRatio * 0.7f + highSatRatio * 0.45f).coerceIn(0.05f, 0.92f)
        scores[SceneType.INDOOR] = ((warmRatio * 0.9f) + (neutralRatio * 0.55f) + (if (skyRatio < 0.05f) 0.28f else 0f) + (if (darkRatio in 0.12f..0.48f) 0.18f else 0f)).coerceIn(0.05f, 0.92f)
        scores[SceneType.GENERAL] = 0.32f

        val sum = scores.values.sum().coerceAtLeast(0.001f)
        return scores.mapValues { (it.value / sum).coerceIn(0f, 1f) }
    }

    /**
     * Objective 8-factor photography quality analyzer computing sharpness (Laplacian),
     * focus (center/ROI ratio), motion blur (directional Sobel anisotropy), exposure
     * (histogram clipping & mean EV), subject completeness, face sharpness, occlusion,
     * and composition integrity.
     */
    private fun analyzeQuality(
        pixels: IntArray,
        luma: FloatArray,
        w: Int,
        h: Int,
        faces: List<DetectedFaceInfo>
    ): QualityAnalysis {
        // 1. Sharpness via Laplacian variance
        val globalLapVar = computeLaplacianVariance(luma, w, h, 1, 1, w - 1, h - 1)
        val sharpness = (sqrt(globalLapVar) / 28f * 100f).coerceIn(10f, 100f)

        // 2. Focus (subject / face / center sharpness ratio vs full frame)
        val roiRect = if (faces.isNotEmpty()) {
            val main = faces.maxByOrNull { (it.rightRatio - it.leftRatio) * (it.bottomRatio - it.topRatio) }!!
            Rect(
                (main.leftRatio * w).toInt().coerceIn(1, w - 2),
                (main.topRatio * h).toInt().coerceIn(1, h - 2),
                (main.rightRatio * w).toInt().coerceIn(2, w - 1),
                (main.bottomRatio * h).toInt().coerceIn(2, h - 1)
            )
        } else {
            Rect(w / 4, h / 4, (w * 3) / 4, (h * 3) / 4)
        }
        val roiLapVar = computeLaplacianVariance(luma, w, h, roiRect.left, roiRect.top, roiRect.right, roiRect.bottom)
        val roiSharp = (sqrt(roiLapVar) / 26f * 100f).coerceIn(10f, 100f)
        val focusRatio = if (globalLapVar > 1f) (roiLapVar / globalLapVar).coerceIn(0.4f, 1.8f) else 1f
        val focus = (roiSharp * 0.65f + (focusRatio / 1.4f * 35f)).coerceIn(10f, 100f)

        // 3. Motion blur via directional gradient anisotropy (|Gx| vs |Gy|)
        var sumGx = 0f; var sumGy = 0f
        val step = max(1, min(w, h) / 64)
        var y = 1
        while (y < h - 1) {
            var x = 1
            while (x < w - 1) {
                sumGx += abs(luma[y * w + (x + 1)] - luma[y * w + (x - 1)])
                sumGy += abs(luma[(y + 1) * w + x] - luma[(y - 1) * w + x])
                x += step
            }
            y += step
        }
        val dirRatio = if (max(sumGx, sumGy) > 1f) min(sumGx, sumGy) / max(sumGx, sumGy) else 1f
        val motionBlur = (sharpness * 0.6f + dirRatio * 40f).coerceIn(15f, 100f)

        // 4. Exposure via luminance mean + shadow/highlight clipping
        val totalPx = luma.size.coerceAtLeast(1)
        var sumL = 0f; var under = 0; var over = 0
        for (l in luma) {
            sumL += l
            if (l < 12f) under++
            if (l > 243f) over++
        }
        val meanL = sumL / totalPx
        val underRatio = under.toFloat() / totalPx
        val overRatio = over.toFloat() / totalPx
        val meanPenalty = (abs(meanL - 122f) / 110f) * 45f
        val clipPenalty = ((underRatio + overRatio) * 140f).coerceAtMost(55f)
        val exposure = (100f - meanPenalty - clipPenalty).coerceIn(10f, 100f)

        // 5. Subject completeness (margin check for detected faces)
        val completeness = if (faces.isNotEmpty()) {
            val worstEdgePenalty = faces.maxOf { f ->
                var p = 0f
                if (f.leftRatio < 0.025f) p += 28f
                if (f.rightRatio > 0.975f) p += 28f
                if (f.topRatio < 0.025f) p += 32f
                if (f.bottomRatio > 0.985f) p += 20f
                p
            }
            (100f - worstEdgePenalty).coerceIn(20f, 100f)
        } else {
            // Check high-contrast content isn't harshly truncated at frame border
            val borderEnergy = computeBorderEnergy(luma, w, h)
            (92f - (borderEnergy * 35f).coerceAtMost(30f)).coerceIn(50f, 95f)
        }

        // 6. Face sharpness & eye-open expression score
        val faceSharpness = if (faces.isNotEmpty()) {
            val perFace = faces.map { f ->
                val fLap = computeLaplacianVariance(
                    luma, w, h,
                    (f.leftRatio * w).toInt().coerceIn(1, w - 2),
                    (f.topRatio * h).toInt().coerceIn(1, h - 2),
                    (f.rightRatio * w).toInt().coerceIn(2, w - 1),
                    (f.bottomRatio * h).toInt().coerceIn(2, h - 1)
                )
                val fSharp = (sqrt(fLap) / 24f * 100f).coerceIn(15f, 100f)
                val eyeBonus = when {
                    f.leftEyeOpenProb >= 0f && f.rightEyeOpenProb >= 0f ->
                        ((f.leftEyeOpenProb + f.rightEyeOpenProb) * 0.5f - 0.5f) * 28f
                    else -> 0f
                }
                (fSharp + eyeBonus).coerceIn(10f, 100f)
            }
            perFace.average().toFloat()
        } else {
            sharpness
        }

        // 7. Occlusion (dark vignette / hard obstructing block edges near center/face)
        val centerMean = regionMeanRgb(pixels, w, w / 4, h / 4, (w * 3) / 4, (h * 3) / 4)
        val centerLuma = (centerMean[0] * 0.299f + centerMean[1] * 0.587f + centerMean[2] * 0.114f) * 255f
        val occlusionPenalty = when {
            centerLuma < 22f -> 40f
            faces.isNotEmpty() && faces.any { it.leftEyeOpenProb in 0f..0.15f && it.rightEyeOpenProb in 0f..0.15f } -> 22f
            else -> (underRatio * 30f).coerceAtMost(25f)
        }
        val occlusion = (96f - occlusionPenalty).coerceIn(25f, 98f)

        // 8. Composition (rule of thirds proximity for faces or saliency centroid)
        val (cx, cy) = if (faces.isNotEmpty()) {
            val main = faces.maxByOrNull { (it.rightRatio - it.leftRatio) * (it.bottomRatio - it.topRatio) }!!
            ((main.leftRatio + main.rightRatio) * 0.5f) to ((main.topRatio + main.bottomRatio) * 0.5f)
        } else {
            computeEdgeCentroid(luma, w, h)
        }
        val thirds = listOf(1f / 3f to 1f / 3f, 2f / 3f to 1f / 3f, 1f / 3f to 2f / 3f, 2f / 3f to 2f / 3f, 0.5f to 0.42f)
        val minDist = thirds.minOf { (tx, ty) -> sqrt((cx - tx) * (cx - tx) + (cy - ty) * (cy - ty)) }
        val tiltPenalty = faces.maxOfOrNull { abs(it.headEulerZ) * 0.45f }?.coerceAtMost(18f) ?: 0f
        val composition = (100f - (minDist * 85f) - tiltPenalty).coerceIn(30f, 98f)

        val overall = if (faces.isNotEmpty()) {
            (sharpness * 0.16f + focus * 0.18f + motionBlur * 0.12f + exposure * 0.14f +
                completeness * 0.12f + faceSharpness * 0.14f + occlusion * 0.06f + composition * 0.08f)
        } else {
            (sharpness * 0.24f + focus * 0.20f + motionBlur * 0.14f + exposure * 0.18f +
                completeness * 0.08f + occlusion * 0.06f + composition * 0.10f)
        }.coerceIn(0f, 100f)

        val suggested = mutableListOf<IssueTag>()
        if (sharpness < 45f || focus < 45f) suggested += IssueTag.OUT_OF_FOCUS
        if (motionBlur < 42f) suggested += IssueTag.MOTION_BLUR
        if (meanL < 68f || underRatio > 0.28f) suggested += IssueTag.UNDEREXPOSED
        if (meanL > 192f || overRatio > 0.24f) suggested += IssueTag.OVEREXPOSED
        if (composition < 52f) suggested += IssueTag.BAD_COMPOSITION
        if (completeness < 60f || occlusion < 58f) suggested += IssueTag.OCCLUSION
        if (faces.any { it.leftEyeOpenProb in 0f..0.25f && it.rightEyeOpenProb in 0f..0.25f }) {
            suggested += IssueTag.BAD_EXPRESSION
        }

        val reasons = mutableListOf<String>()
        if (sharpness >= 75f) reasons += "清晰度佳 (${sharpness.toInt()})"
        if (focus >= 75f) reasons += "對焦精準 (${focus.toInt()})"
        if (exposure >= 78f) reasons += "曝光均衡 (${exposure.toInt()})"
        if (faces.isNotEmpty() && faceSharpness >= 72f) reasons += "臉部清晰 (${faceSharpness.toInt()})"
        if (completeness >= 85f && faces.isNotEmpty()) reasons += "人物完整無裁切"
        if (composition >= 75f) reasons += "構圖穩健 (${composition.toInt()})"
        if (reasons.isEmpty()) {
            reasons += if (suggested.isNotEmpty()) {
                "偵測到：${suggested.joinToString("、") { it.labelZh }}"
            } else {
                "整體畫質尚可 (${overall.toInt()} 分)"
            }
        }

        return QualityAnalysis(
            overallScore = overall,
            sharpnessScore = sharpness,
            focusScore = focus,
            motionBlurScore = motionBlur,
            exposureScore = exposure,
            subjectCompletenessScore = completeness,
            faceSharpnessScore = faceSharpness,
            occlusionScore = occlusion,
            compositionScore = composition,
            recommendationReason = reasons.take(3).joinToString(" · "),
            suggestedIssues = suggested
        )
    }

    private fun computeLaplacianVariance(
        luma: FloatArray, w: Int, h: Int, x0: Int, y0: Int, x1: Int, y1: Int
    ): Float {
        val sx = x0.coerceIn(1, w - 2)
        val sy = y0.coerceIn(1, h - 2)
        val ex = x1.coerceIn(sx + 1, w - 1)
        val ey = y1.coerceIn(sy + 1, h - 1)
        val step = max(1, min(ex - sx, ey - sy) / 48)
        var sum = 0.0; var sumSq = 0.0; var count = 0
        var y = sy
        while (y < ey) {
            var x = sx
            while (x < ex) {
                val c = luma[y * w + x]
                val lap = (-4f * c + luma[(y - 1) * w + x] + luma[(y + 1) * w + x] +
                    luma[y * w + (x - 1)] + luma[y * w + (x + 1)]).toDouble()
                sum += lap
                sumSq += lap * lap
                count++
                x += step
            }
            y += step
        }
        if (count <= 1) return 0f
        val mean = sum / count
        return (sumSq / count - mean * mean).toFloat().coerceAtLeast(0f)
    }

    private fun computeBorderEnergy(luma: FloatArray, w: Int, h: Int): Float {
        var energy = 0f; var count = 0
        for (x in 1 until w - 1 step max(1, w / 32)) {
            energy += abs(luma[x] - luma[w + x]) / 255f
            energy += abs(luma[(h - 1) * w + x] - luma[(h - 2) * w + x]) / 255f
            count += 2
        }
        return if (count > 0) energy / count else 0f
    }

    private fun computeEdgeCentroid(luma: FloatArray, w: Int, h: Int): Pair<Float, Float> {
        val step = max(1, min(w, h) / 40)
        var sumW = 0f; var sumX = 0f; var sumY = 0f
        var y = 1
        while (y < h - 1) {
            var x = 1
            while (x < w - 1) {
                val mag = abs(luma[y * w + (x + 1)] - luma[y * w + (x - 1)]) +
                    abs(luma[(y + 1) * w + x] - luma[(y - 1) * w + x])
                if (mag > 24f) {
                    sumW += mag
                    sumX += mag * (x.toFloat() / w)
                    sumY += mag * (y.toFloat() / h)
                }
                x += step
            }
            y += step
        }
        return if (sumW > 0f) (sumX / sumW) to (sumY / sumW) else 0.5f to 0.5f
    }

    private fun sampleBoxLuma(pixels: IntArray, w: Int, h: Int, cx: Int, cy: Int, rx: Int, ry: Int): Float {
        var sum = 0f; var count = 0
        val y0 = (cy - ry).coerceAtLeast(0); val y1 = (cy + ry).coerceAtMost(h - 1)
        val x0 = (cx - rx).coerceAtLeast(0); val x1 = (cx + rx).coerceAtMost(w - 1)
        val step = max(1, min(rx, ry))
        var y = y0
        while (y <= y1) {
            var x = x0
            while (x <= x1) {
                val c = pixels[y * w + x]
                sum += 0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)
                count++
                x += step
            }
            y += step
        }
        return if (count > 0) sum / count else 0f
    }

    private fun regionMeanRgb(pixels: IntArray, w: Int, x0: Int, y0: Int, x1: Int, y1: Int): FloatArray {
        val sx = x0.coerceAtLeast(0); val sy = y0.coerceAtLeast(0)
        val ex = x1.coerceAtLeast(sx + 1); val ey = y1.coerceAtLeast(sy + 1)
        val step = max(1, min(ex - sx, ey - sy) / 10)
        var r = 0f; var g = 0f; var b = 0f; var n = 0
        var y = sy
        while (y < ey) {
            var x = sx
            while (x < ex) {
                val idx = y * w + x
                if (idx in pixels.indices) {
                    val c = pixels[idx]
                    r += ((c shr 16) and 0xFF) / 255f
                    g += ((c shr 8) and 0xFF) / 255f
                    b += (c and 0xFF) / 255f
                    n++
                }
                x += step
            }
            y += step
        }
        return if (n > 0) floatArrayOf(r / n, g / n, b / n) else floatArrayOf(0f, 0f, 0f)
    }

    fun l2Normalize(vec: FloatArray): FloatArray {
        var sumSq = 0f
        for (v in vec) sumSq += v * v
        val norm = sqrt(sumSq)
        if (norm < 1e-6f) return vec
        return FloatArray(vec.size) { vec[it] / norm }
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0f
        var dot = 0f; var na = 0f; var nb = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        val denom = sqrt(na * nb)
        return if (denom < 1e-6f) 0f else (dot / denom).coerceIn(-1f, 1f)
    }

    fun hammingSimilarity(a: Long, b: Long): Float {
        val dist = java.lang.Long.bitCount(a xor b)
        return 1f - (dist / 64f)
    }

    fun floatArrayToBytes(arr: FloatArray): ByteArray {
        val buf = ByteBuffer.allocate(arr.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (f in arr) buf.putFloat(f)
        return buf.array()
    }

    fun bytesToFloatArray(bytes: ByteArray): FloatArray {
        if (bytes.isEmpty() || bytes.size % 4 != 0) return FloatArray(0)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(bytes.size / 4) { buf.getFloat() }
    }
}
