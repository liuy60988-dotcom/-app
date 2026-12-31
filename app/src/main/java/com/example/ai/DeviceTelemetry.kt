package com.example.ai

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.example.settings.AiMode

data class HardwareSnapshot(
    val cpuCores: Int,
    val availableMemoryMb: Long,
    val totalMemoryMb: Long,
    val isLowMemory: Boolean,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val thermalStatusLabel: String,
    val thermalLevel: Int, // 0=normal .. 4+=severe/critical
    val gpuSupported: Boolean,
    val activeBackend: String
)

data class ExecutionPlan(
    val effectiveMode: AiMode,
    val targetResolutionPx: Int,
    val maxConcurrency: Int,
    val throttleDelayMs: Long,
    val useGpuIfAvailable: Boolean,
    val backendLabel: String,
    val adaptationReason: String
)

object DeviceTelemetry {

    fun captureSnapshot(context: Context, gpuPreferenceEnabled: Boolean): HardwareSnapshot {
        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val availMb = memInfo.availMem / (1024L * 1024L)
        val totalMb = memInfo.totalMem / (1024L * 1024L)
        val isLowMemory = memInfo.lowMemory || (availMb in 1..600)

        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100 / scale) else 100
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val (thermalLevel, thermalLabel) = readThermalStatus(context)

        // Check OpenGL ES 3.0+ capability as baseline indicator for GPU delegate readiness
        val configInfo = am?.deviceConfigurationInfo
        val gpuCapable = (configInfo?.reqGlEsVersion ?: 0) >= 0x30000

        // Guaranteed CPU fallback when GPU disabled or unavailable
        val backend = if (gpuPreferenceEnabled && gpuCapable) {
            "CPU / NNAPI-Ready (GPU 可用，含 CPU 後備)"
        } else {
            "CPU 後備運算"
        }

        return HardwareSnapshot(
            cpuCores = cpuCores,
            availableMemoryMb = availMb,
            totalMemoryMb = totalMb,
            isLowMemory = isLowMemory,
            batteryPercent = batteryPct,
            isCharging = isCharging,
            thermalStatusLabel = thermalLabel,
            thermalLevel = thermalLevel,
            gpuSupported = gpuCapable,
            activeBackend = backend
        )
    }

    fun buildExecutionPlan(
        requestedMode: AiMode,
        snapshot: HardwareSnapshot,
        gpuPreferenceEnabled: Boolean,
        thermalThrottlingEnabled: Boolean
    ): ExecutionPlan {
        var resolution = requestedMode.targetResolutionPx
        var concurrency = requestedMode.maxConcurrency
        var delayMs = 0L
        val reasons = mutableListOf<String>()

        // Low memory adaptation
        if (snapshot.isLowMemory) {
            resolution = minOf(resolution, 256)
            concurrency = 1
            delayMs = maxOf(delayMs, 120L)
            reasons += "可用記憶體偏低 (${snapshot.availableMemoryMb}MB)"
        } else if (snapshot.availableMemoryMb in 601..1200 && resolution > 384) {
            resolution = 384
            concurrency = 1
            reasons += "記憶體中等，解析度調整為 384px"
        }

        // Low CPU core count
        if (snapshot.cpuCores <= 4 && concurrency > 1) {
            concurrency = 1
            reasons += "CPU 核心數較少 (${snapshot.cpuCores})"
        }

        // Low battery adaptation
        if (!snapshot.isCharging && snapshot.batteryPercent <= 15) {
            resolution = minOf(resolution, 256)
            concurrency = 1
            delayMs = maxOf(delayMs, 150L)
            reasons += "電量低於 15%，自動節電降速"
        }

        // Thermal throttling
        if (thermalThrottlingEnabled) {
            when {
                snapshot.thermalLevel >= 4 -> {
                    resolution = 256
                    concurrency = 1
                    delayMs = maxOf(delayMs, 600L)
                    reasons += "裝置高溫 (${snapshot.thermalStatusLabel})，強制降載"
                }
                snapshot.thermalLevel >= 3 -> {
                    resolution = minOf(resolution, 256)
                    concurrency = 1
                    delayMs = maxOf(delayMs, 300L)
                    reasons += "裝置溫度偏高 (${snapshot.thermalStatusLabel})，降低解析度"
                }
                snapshot.thermalLevel == 2 -> {
                    resolution = minOf(resolution, 384)
                    concurrency = 1
                    delayMs = maxOf(delayMs, 100L)
                    reasons += "裝置微溫，適度節流"
                }
            }
        }

        val effectiveMode = when {
            resolution <= 256 -> AiMode.FAST
            resolution <= 384 -> AiMode.BALANCED
            else -> AiMode.HIGH_PRECISION
        }

        val useGpu = gpuPreferenceEnabled && snapshot.gpuSupported
        val backendLabel = if (useGpu) "CPU/GPU 自適應 (CPU 後備)" else "CPU"
        val adaptationReason = if (reasons.isEmpty()) {
            "硬體狀態良好，依 ${requestedMode.labelZh} 全速運作"
        } else {
            reasons.joinToString("；")
        }

        return ExecutionPlan(
            effectiveMode = effectiveMode,
            targetResolutionPx = resolution,
            maxConcurrency = concurrency,
            throttleDelayMs = delayMs,
            useGpuIfAvailable = useGpu,
            backendLabel = backendLabel,
            adaptationReason = adaptationReason
        )
    }

    private fun readThermalStatus(context: Context): Pair<Int, String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return 0 to "正常 (Android <10 無 API)"
        }
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return 0 to "正常"
        return when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> 0 to "正常"
            PowerManager.THERMAL_STATUS_LIGHT -> 1 to "輕微升溫"
            PowerManager.THERMAL_STATUS_MODERATE -> 2 to "中度溫熱"
            PowerManager.THERMAL_STATUS_SEVERE -> 3 to "偏高溫"
            PowerManager.THERMAL_STATUS_CRITICAL -> 4 to "臨界高溫"
            PowerManager.THERMAL_STATUS_EMERGENCY -> 5 to "緊急高溫"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> 6 to "過熱關機警示"
            else -> 0 to "正常"
        }
    }
}
