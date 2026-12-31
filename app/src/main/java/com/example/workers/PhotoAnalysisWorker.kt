package com.example.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import com.example.PhotoReviewApp
import com.example.ai.DeviceTelemetry
import com.example.ai.LocalAiEngine
import com.example.data.db.AnalysisStatus
import com.example.data.db.AnalysisTaskEntity
import com.example.data.db.TaskState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

class PhotoAnalysisWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val projectId = inputData.getLong(KEY_PROJECT_ID, -1L)
        if (projectId <= 0L) return Result.failure()

        val app = applicationContext as? PhotoReviewApp ?: return Result.failure()
        val repo = app.container.repository
        val settings = app.container.settingsRepository.settingsFlow.first()
        val aiEngine = LocalAiEngine(applicationContext)

        val pendingPhotos = repo.getPendingAnalysisPhotos(projectId)
        val existingTask = repo.getLatestTaskForProject(projectId)
        val totalToProcess = maxOf(pendingPhotos.size, existingTask?.totalCount ?: pendingPhotos.size)

        if (pendingPhotos.isEmpty()) {
            if (settings.autoGroupAfterAnalysis) {
                repo.runAutoGrouping(projectId, settings.weights, settings.similarityThreshold)
            }
            existingTask?.let {
                repo.updateTask(
                    it.copy(
                        state = TaskState.COMPLETED.name,
                        processedCount = it.totalCount,
                        currentFileName = "",
                        updatedAtMs = System.currentTimeMillis(),
                        message = "已完成所有照片分析與自動分組"
                    )
                )
            }
            return Result.success()
        }

        val initialDone = (totalToProcess - pendingPhotos.size).coerceAtLeast(0)
        val taskId = existingTask?.id ?: repo.insertTask(
            AnalysisTaskEntity(
                projectId = projectId,
                state = TaskState.RUNNING.name,
                totalCount = totalToProcess,
                processedCount = initialDone,
                modeName = settings.aiMode.name,
                workRequestId = id.toString(),
                message = "準備本機 AI 離線分析…"
            )
        )

        var processed = initialDone
        var failed = existingTask?.failedCount ?: 0

        for (photo in pendingPhotos) {
            if (isStopped) {
                repo.updateTaskState(taskId, TaskState.PAUSED.name, "分析已暫停，可隨時繼續")
                return Result.success()
            }

            // Check if user requested pause via DB state
            val latestTask = repo.getLatestTaskForProject(projectId)
            if (latestTask?.state == TaskState.PAUSED.name || latestTask?.state == TaskState.CANCELLED.name) {
                return Result.success()
            }

            // Real-time hardware & thermal adaptation before each photo (memory-safe!)
            val snapshot = DeviceTelemetry.captureSnapshot(applicationContext, settings.enableGpuAcceleration)
            val plan = DeviceTelemetry.buildExecutionPlan(
                requestedMode = settings.aiMode,
                snapshot = snapshot,
                gpuPreferenceEnabled = settings.enableGpuAcceleration,
                thermalThrottlingEnabled = settings.enableThermalThrottling
            )

            repo.updateTask(
                AnalysisTaskEntity(
                    id = taskId,
                    projectId = projectId,
                    state = TaskState.RUNNING.name,
                    totalCount = totalToProcess,
                    processedCount = processed,
                    failedCount = failed,
                    currentFileName = photo.fileName,
                    modeName = plan.effectiveMode.name,
                    activeResolutionPx = plan.targetResolutionPx,
                    activeBackend = plan.backendLabel,
                    thermalNote = "${snapshot.thermalStatusLabel} · ${plan.adaptationReason}",
                    workRequestId = id.toString(),
                    startedAtMs = latestTask?.startedAtMs ?: System.currentTimeMillis(),
                    updatedAtMs = System.currentTimeMillis(),
                    message = "分析中 (${processed + 1}/$totalToProcess)：${photo.fileName}"
                )
            )

            repo.updatePhotoAnalysisStatus(photo.id, AnalysisStatus.ANALYZING.name, null)

            val result = aiEngine.analyzePhotoSuspend(photo, plan)
            repo.saveSingleAnalysisResult(result.updatedPhoto, result.embedding)

            if (result.updatedPhoto.analysisStatus == AnalysisStatus.DECODE_ERROR.name) {
                failed++
            }
            processed++

            if (plan.throttleDelayMs > 0L) {
                delay(plan.throttleDelayMs)
            }
        }

        if (settings.autoGroupAfterAnalysis) {
            repo.updateTaskState(taskId, TaskState.RUNNING.name, "正在執行相似照片自動分組…")
            repo.runAutoGrouping(projectId, settings.weights, settings.similarityThreshold)
        }

        val finalTask = AnalysisTaskEntity(
            id = taskId,
            projectId = projectId,
            state = TaskState.COMPLETED.name,
            totalCount = totalToProcess,
            processedCount = processed,
            failedCount = failed,
            currentFileName = "",
            modeName = settings.aiMode.name,
            activeResolutionPx = settings.aiMode.targetResolutionPx,
            activeBackend = "CPU/GPU 自適應",
            thermalNote = "已完成",
            workRequestId = id.toString(),
            startedAtMs = existingTask?.startedAtMs ?: System.currentTimeMillis(),
            updatedAtMs = System.currentTimeMillis(),
            message = if (failed > 0) "分析完成（成功 ${processed - failed}，解碼失敗 $failed）" else "全部 $processed 張照片分析完成"
        )
        repo.updateTask(finalTask)

        return Result.success(Data.Builder().putInt(KEY_PROCESSED, processed).build())
    }

    companion object {
        const val KEY_PROJECT_ID = "project_id"
        const val KEY_PROCESSED = "processed"
        const val WORK_NAME_PREFIX = "photo_analysis_project_"

        fun workNameFor(projectId: Long): String = "$WORK_NAME_PREFIX$projectId"
    }
}
