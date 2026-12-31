package com.example.domain

import com.example.ai.LocalCvFeatureExtractor
import com.example.data.db.AnalysisStatus
import com.example.data.db.PhotoEmbeddingEntity
import com.example.data.db.PhotoEntity
import com.example.data.db.PhotoGroupEntity
import com.example.data.db.SceneType
import com.example.settings.SimilarityWeights
import kotlin.math.abs
import kotlin.math.exp

data class SimilarityBreakdown(
    val total: Float,
    val timeScore: Float,
    val sceneScore: Float,
    val personScore: Float,
    val visualScore: Float,
    val blockedByGuardrail: Boolean = false
)

data class GroupingResult(
    val groups: List<PhotoGroupEntity>,
    val photoAssignments: Map<Long, Pair<Int, Float>>, // photoId -> (groupIndex in groups list, simToGroup)
    val bestPhotoIds: Set<Long>
)

object GroupingEngine {

    /**
     * Computes pairwise multi-factor similarity combining:
     * - Time (default 15%)
     * - Scene (default 20%)
     * - Person (default 25%)
     * - Visual content & perceptual hash (default 40%)
     */
    fun computeSimilarity(
        a: PhotoEntity,
        ea: PhotoEmbeddingEntity,
        b: PhotoEntity,
        eb: PhotoEmbeddingEntity,
        weights: SimilarityWeights
    ): SimilarityBreakdown {
        val w = weights.normalized()

        // 1. Time similarity (EXIF timestamp when present, neutral 0.45 otherwise)
        val timeScore = computeTimeSimilarity(a.capturedAtMs, b.capturedAtMs)

        // 2. Scene similarity from probability distribution
        val probsA = parseSceneProbs(ea.sceneProbabilitiesCsv)
        val probsB = parseSceneProbs(eb.sceneProbabilitiesCsv)
        val sceneScore = computeSceneSimilarity(probsA, probsB, a.sceneType, b.sceneType)

        // 3. Visual content similarity (128-dim descriptor + dHash + pHash)
        val visA = LocalCvFeatureExtractor.bytesToFloatArray(ea.visualVector)
        val visB = LocalCvFeatureExtractor.bytesToFloatArray(eb.visualVector)
        val vecSim = if (visA.isNotEmpty() && visB.isNotEmpty()) {
            ((LocalCvFeatureExtractor.cosineSimilarity(visA, visB) + 1f) * 0.5f).coerceIn(0f, 1f)
        } else 0.5f
        val dSim = LocalCvFeatureExtractor.hammingSimilarity(ea.dHash, eb.dHash)
        val pSim = LocalCvFeatureExtractor.hammingSimilarity(ea.pHash, eb.pHash)
        val visualScore = (vecSim * 0.55f + dSim * 0.25f + pSim * 0.20f).coerceIn(0f, 1f)

        // 4. Anonymous person similarity (face count compatibility + appearance vector + pose)
        val personScore = computePersonSimilarity(a, ea, b, eb)

        // Guardrails to prevent wrongly merging distinct scenes or distinct people
        val differentStrongScenes = a.sceneType != b.sceneType &&
            a.sceneType != SceneType.GENERAL.name &&
            b.sceneType != SceneType.GENERAL.name &&
            a.sceneConfidence >= 0.22f &&
            b.sceneConfidence >= 0.22f &&
            sceneScore < 0.55f &&
            visualScore < 0.88f

        val differentPersonCount = (a.faceCount > 0 || b.faceCount > 0) &&
            abs(a.faceCount - b.faceCount) >= 2 &&
            minOf(a.faceCount, b.faceCount) == 0

        val sigA = LocalCvFeatureExtractor.bytesToFloatArray(ea.faceSignatureVector)
        val sigB = LocalCvFeatureExtractor.bytesToFloatArray(eb.faceSignatureVector)
        val distinctFaceAppearance = a.faceCount > 0 && b.faceCount > 0 &&
            sigA.isNotEmpty() && sigB.isNotEmpty() &&
            LocalCvFeatureExtractor.cosineSimilarity(sigA, sigB) < 0.52f &&
            visualScore < 0.86f

        val blocked = differentStrongScenes || differentPersonCount || distinctFaceAppearance

        val totalRaw = (timeScore * w.timeWeight) +
            (sceneScore * w.sceneWeight) +
            (personScore * w.personWeight) +
            (visualScore * w.visualWeight)

        val total = if (blocked) minOf(totalRaw * 0.6f, 0.45f) else totalRaw.coerceIn(0f, 1f)

        return SimilarityBreakdown(
            total = total,
            timeScore = timeScore,
            sceneScore = sceneScore,
            personScore = personScore,
            visualScore = visualScore,
            blockedByGuardrail = blocked
        )
    }

    /**
     * Groups analyzed photos using time-sorted agglomerative / connected-component clustering.
     * Singletons and unanalyzed photos are assigned to the 待分類區 (unassigned group).
     */
    fun clusterPhotos(
        projectId: Long,
        photos: List<PhotoEntity>,
        embeddings: Map<Long, PhotoEmbeddingEntity>,
        weights: SimilarityWeights,
        threshold: Float
    ): GroupingResult {
        val analyzed = photos
            .filter { it.analysisStatus == AnalysisStatus.DONE.name && embeddings.containsKey(it.id) }
            .sortedBy { it.capturedAtMs ?: it.importedAtMs }

        val unanalyzed = photos.filter { it.analysisStatus != AnalysisStatus.DONE.name || !embeddings.containsKey(it.id) }

        val n = analyzed.size
        val parent = IntArray(n) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) r = parent[r]
            var curr = x
            while (parent[curr] != r) {
                val next = parent[curr]
                parent[curr] = r
                curr = next
            }
            return r
        }
        fun union(x: Int, y: Int) {
            val rx = find(x); val ry = find(y)
            if (rx != ry) parent[ry] = rx
        }

        val pairSimSum = FloatArray(n)
        val pairSimCount = IntArray(n)
        val simCache = HashMap<Long, Float>()

        // Compare each photo against a generous window + global scene matches to remain O(n*k)
        // for thousands of photos while still grouping non-adjacent similar shots!
        val localWindow = 40
        for (i in 0 until n) {
            val pa = analyzed[i]
            val ea = embeddings[pa.id]!!
            // Windowed comparison around timestamp order
            val endJ = minOf(n, i + localWindow)
            for (j in i + 1 until endJ) {
                val pb = analyzed[j]
                val eb = embeddings[pb.id]!!
                val sim = computeSimilarity(pa, ea, pb, eb, weights)
                if (!sim.blockedByGuardrail && sim.total >= threshold) {
                    union(i, j)
                    pairSimSum[i] += sim.total; pairSimCount[i]++
                    pairSimSum[j] += sim.total; pairSimCount[j]++
                    val key = (i.toLong() shl 32) or (j.toLong() and 0xFFFFFFFFL)
                    simCache[key] = sim.total
                }
            }
        }

        // Cross-window match for same scene + strong visual match (up to 120 samples per photo)
        val byScene = analyzed.withIndex().groupBy { it.value.sceneType }
        for ((_, list) in byScene) {
            val m = list.size
            for (aIdx in 0 until m) {
                val i = list[aIdx].index
                val pa = list[aIdx].value
                val ea = embeddings[pa.id]!!
                val step = if (m > 80) (m / 60).coerceAtLeast(1) else 1
                var bIdx = aIdx + 1
                var checked = 0
                while (bIdx < m && checked < 60) {
                    val j = list[bIdx].index
                    if (find(i) != find(j)) {
                        val pb = list[bIdx].value
                        val eb = embeddings[pb.id]!!
                        val sim = computeSimilarity(pa, ea, pb, eb, weights)
                        if (!sim.blockedByGuardrail && sim.total >= threshold) {
                            union(i, j)
                            pairSimSum[i] += sim.total; pairSimCount[i]++
                            pairSimSum[j] += sim.total; pairSimCount[j]++
                        }
                    }
                    bIdx += step
                    checked++
                }
            }
        }

        val clusters = (0 until n).groupBy { find(it) }.values.toList()
        val realClusters = clusters.filter { it.size >= 2 }
            .sortedBy { cluster -> cluster.minOf { analyzed[it].capturedAtMs ?: analyzed[it].importedAtMs } }
        val singletons = clusters.filter { it.size == 1 }.flatten().map { analyzed[it] }

        val groups = mutableListOf<PhotoGroupEntity>()
        val assignments = mutableMapOf<Long, Pair<Int, Float>>()
        val bestIds = mutableSetOf<Long>()

        realClusters.forEachIndexed { idx, memberIndices ->
            val members = memberIndices.map { analyzed[it] }
            val best = members.maxByOrNull { it.overallQualityScore }
            val rep = best ?: members.first()
            val sims = memberIndices.map { mi ->
                if (pairSimCount[mi] > 0) pairSimSum[mi] / pairSimCount[mi] else threshold
            }
            val avgSim = if (sims.isNotEmpty()) sims.average().toFloat() else threshold
            val dominantScene = members.groupingBy { it.sceneType }.eachCount().maxByOrNull { it.value }?.key
                ?: SceneType.GENERAL.name

            val groupIdx = groups.size
            groups += PhotoGroupEntity(
                projectId = projectId,
                groupNumber = idx + 1,
                label = "第 ${idx + 1} 組",
                representativePhotoId = rep.id,
                bestPhotoId = best?.id,
                avgSimilarity = avgSim,
                isUnassigned = false,
                isManual = false,
                sceneHint = dominantScene
            )
            best?.let { bestIds += it.id }

            memberIndices.forEachIndexed { mPos, mi ->
                val p = analyzed[mi]
                assignments[p.id] = groupIdx to sims[mPos]
            }
        }

        val pendingPhotos = singletons + unanalyzed
        if (pendingPhotos.isNotEmpty() || groups.isEmpty()) {
            val unassignedIdx = groups.size
            groups += PhotoGroupEntity(
                projectId = projectId,
                groupNumber = 0,
                label = "待分類區",
                representativePhotoId = pendingPhotos.firstOrNull()?.id,
                bestPhotoId = null,
                avgSimilarity = 0f,
                isUnassigned = true,
                isManual = false,
                sceneHint = SceneType.GENERAL.name
            )
            pendingPhotos.forEach { p ->
                assignments[p.id] = unassignedIdx to 0f
            }
        }

        return GroupingResult(
            groups = groups,
            photoAssignments = assignments,
            bestPhotoIds = bestIds
        )
    }

    private fun computeTimeSimilarity(tA: Long?, tB: Long?): Float {
        if (tA == null || tB == null) return 0.45f
        val diffSec = abs(tA - tB) / 1000.0
        return when {
            diffSec <= 3.0 -> 1.0f
            diffSec <= 12.0 -> 0.88f
            diffSec <= 45.0 -> 0.72f
            diffSec <= 180.0 -> 0.50f
            diffSec <= 900.0 -> 0.30f
            else -> (0.25 * exp(-diffSec / 3600.0)).toFloat().coerceIn(0f, 0.25f)
        }
    }

    private fun computeSceneSimilarity(
        probsA: Map<String, Float>,
        probsB: Map<String, Float>,
        sceneA: String,
        sceneB: String
    ): Float {
        if (probsA.isNotEmpty() && probsB.isNotEmpty()) {
            val keys = probsA.keys + probsB.keys
            var dot = 0f; var na = 0f; var nb = 0f
            for (k in keys) {
                val va = probsA[k] ?: 0f
                val vb = probsB[k] ?: 0f
                dot += va * vb
                na += va * va
                nb += vb * vb
            }
            val denom = kotlin.math.sqrt(na * nb)
            val cos = if (denom > 1e-6f) (dot / denom).coerceIn(0f, 1f) else 0f
            val bonus = if (sceneA == sceneB) 0.15f else -0.10f
            return (cos + bonus).coerceIn(0f, 1f)
        }
        return if (sceneA == sceneB) 0.90f else 0.20f
    }

    private fun computePersonSimilarity(
        a: PhotoEntity,
        ea: PhotoEmbeddingEntity,
        b: PhotoEntity,
        eb: PhotoEmbeddingEntity
    ): Float {
        if (a.faceCount == 0 && b.faceCount == 0) {
            // Neither has faces — neutral compatibility so non-portrait scenes rely on visual+scene
            return 0.65f
        }
        if ((a.faceCount == 0) != (b.faceCount == 0)) {
            return 0.18f
        }
        val countRatio = minOf(a.faceCount, b.faceCount).toFloat() / maxOf(a.faceCount, b.faceCount).toFloat()
        val sigA = LocalCvFeatureExtractor.bytesToFloatArray(ea.faceSignatureVector)
        val sigB = LocalCvFeatureExtractor.bytesToFloatArray(eb.faceSignatureVector)
        val appearanceSim = if (sigA.isNotEmpty() && sigB.isNotEmpty()) {
            ((LocalCvFeatureExtractor.cosineSimilarity(sigA, sigB) + 1f) * 0.5f).coerceIn(0f, 1f)
        } else 0.55f
        val poseSim = 1f - abs(ea.avgFacePoseScore - eb.avgFacePoseScore).coerceIn(0f, 1f)
        return (countRatio * 0.30f + appearanceSim * 0.55f + poseSim * 0.15f).coerceIn(0f, 1f)
    }

    private fun parseSceneProbs(csv: String): Map<String, Float> {
        if (csv.isBlank()) return emptyMap()
        val map = mutableMapOf<String, Float>()
        csv.split(",").forEach { entry ->
            val parts = entry.split(":")
            if (parts.size == 2) {
                val v = parts[1].toFloatOrNull()
                if (v != null) map[parts[0]] = v
            }
        }
        return map
    }
}
