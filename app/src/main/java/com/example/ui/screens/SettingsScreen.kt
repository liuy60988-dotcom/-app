package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ai.ExecutionPlan
import com.example.ai.HardwareSnapshot
import com.example.domain.BenchmarkSummary
import com.example.settings.AiMode
import com.example.settings.AppSettings
import com.example.settings.SimilarityWeights
import com.example.ui.theme.AmberGold
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.StatusApproved
import com.example.ui.theme.StatusInfo

@Composable
fun SettingsScreen(
    settings: AppSettings,
    hardware: HardwareSnapshot,
    plan: ExecutionPlan,
    benchmarkSummary: BenchmarkSummary?,
    isBenchmarkRunning: Boolean,
    onSelectAiMode: (AiMode) -> Unit,
    onWeightsChange: (SimilarityWeights) -> Unit,
    onResetWeights: () -> Unit,
    onThresholdChange: (Float) -> Unit,
    onGpuToggle: (Boolean) -> Unit,
    onThermalToggle: (Boolean) -> Unit,
    onAutoGroupToggle: (Boolean) -> Unit,
    onDarkModeToggle: (Boolean) -> Unit,
    onRefreshHardware: () -> Unit,
    onRunBenchmark: () -> Unit
) {
    val norm = settings.weights.normalized()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text("系統與 AI 設定", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "所有分析皆在本機完成，依據硬體狀態自動調度負載",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // AI Analysis Mode Selection
        item {
            SettingsCard(title = "AI 分析模式（預設：平衡模式）") {
                AiMode.entries.forEach { mode ->
                    val selected = settings.aiMode == mode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectAiMode(mode) }
                            .padding(vertical = 4.dp)
                            .testTag("ai_mode_${mode.name.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = { onSelectAiMode(mode) },
                            colors = RadioButtonDefaults.colors(selectedColor = AmberGold)
                        )
                        Column(Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(mode.labelZh, style = MaterialTheme.typography.titleSmall, color = if (selected) AmberGold else MaterialTheme.colorScheme.onSurface)
                                Text("${mode.targetResolutionPx}px", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(mode.descriptionZh, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // Real Hardware & Thermal Telemetry Card
        item {
            SettingsCard(
                title = "裝置硬體效能與溫度監控",
                trailing = {
                    IconButton(onClick = onRefreshHardware) {
                        Icon(Icons.Filled.Refresh, contentDescription = "重新偵測硬體", tint = StatusInfo)
                    }
                }
            ) {
                TelemetryRow("CPU 核心數", "${hardware.cpuCores} 核心")
                TelemetryRow("可用 / 總記憶體", "${hardware.availableMemoryMb} / ${hardware.totalMemoryMb} MB")
                TelemetryRow("電池狀態", "${hardware.batteryPercent}%${if (hardware.isCharging) "（充電中）" else ""}")
                TelemetryRow("裝置溫度狀態", hardware.thermalStatusLabel)
                TelemetryRow("GPU 運算支援", if (hardware.gpuSupported) "OpenGL ES 3+ 支援" else "未支援（使用 CPU 後備）")
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.Memory, contentDescription = null, tint = StatusApproved, modifier = Modifier.size(16.dp))
                    Text(
                        text = "目前策略：${plan.effectiveMode.labelZh} · ${plan.targetResolutionPx}px · 併發 ${plan.maxConcurrency} · ${plan.backendLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusApproved
                    )
                }
                Text(
                    text = plan.adaptationReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Similarity Weights & Threshold
        item {
            SettingsCard(
                title = "相似照片分類權重與門檻",
                trailing = {
                    TextButton(onClick = onResetWeights) {
                        Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(15.dp), tint = AmberGold)
                        Spacer(Modifier.width(4.dp))
                        Text("重設", color = AmberGold)
                    }
                }
            ) {
                WeightSliderRow("拍攝時間", norm.timeWeight, settings.weights.timeWeight) {
                    onWeightsChange(settings.weights.copy(timeWeight = it))
                }
                WeightSliderRow("場景辨識", norm.sceneWeight, settings.weights.sceneWeight) {
                    onWeightsChange(settings.weights.copy(sceneWeight = it))
                }
                WeightSliderRow("人物辨識", norm.personWeight, settings.weights.personWeight) {
                    onWeightsChange(settings.weights.copy(personWeight = it))
                }
                WeightSliderRow("畫面內容", norm.visualWeight, settings.weights.visualWeight) {
                    onWeightsChange(settings.weights.copy(visualWeight = it))
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 4.dp))

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("自動分組相似度門檻", style = MaterialTheme.typography.bodyMedium)
                    Text("${(settings.similarityThreshold * 100).toInt()}%", style = MonoMetricStyle, color = AmberGold)
                }
                Slider(
                    value = settings.similarityThreshold,
                    onValueChange = onThresholdChange,
                    valueRange = 0.35f..0.90f,
                    colors = SliderDefaults.colors(thumbColor = AmberGold, activeTrackColor = AmberGold)
                )
            }
        }

        // Runtime Toggles
        item {
            SettingsCard(title = "執行與介面偏好") {
                ToggleRow("啟用 GPU 加速（自動保留 CPU 後備）", settings.enableGpuAcceleration, onGpuToggle)
                ToggleRow("高溫或低電量自動降載", settings.enableThermalThrottling, onThermalToggle)
                ToggleRow("AI 分析完成後自動執行分組", settings.autoGroupAfterAnalysis, onAutoGroupToggle)
                ToggleRow("深色攝影工作站主題（建議預設開啟）", settings.darkMode, onDarkModeToggle)
            }
        }

        // Local Offline Algorithm Self-Test Benchmark
        item {
            SettingsCard(title = "離線 AI 演算法自我檢測") {
                Text(
                    "使用本機生成的合成測試影像（球場連拍、舞台連拍、室內單張、模糊與過曝樣本）驗證分組與品質評分演算法，不會影響任何真實專案。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onRunBenchmark,
                    enabled = !isBenchmarkRunning,
                    colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = Color(0xFF1A1100)),
                    modifier = Modifier.fillMaxWidth().height(46.dp).testTag("run_benchmark_button")
                ) {
                    if (isBenchmarkRunning) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.Black)
                    } else {
                        Icon(Icons.Filled.Science, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(if (isBenchmarkRunning) "檢測中…" else "執行本機自我檢測")
                }

                benchmarkSummary?.let { summary ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            summary.reportLines.forEach { line ->
                                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                            }
                            Text(
                                text = "銳利 > 模糊：${if (summary.sharpBeatBlurry) "通過" else "需調整"} · 均衡 > 過曝：${if (summary.balancedBeatOverexposed) "通過" else "需調整"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (summary.sharpBeatBlurry && summary.balancedBeatOverexposed) StatusApproved else AmberGold,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Privacy & Open Source Model Licenses
        item {
            SettingsCard(title = "隱私保證與開源授權資訊") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.Shield, contentDescription = null, tint = StatusApproved, modifier = Modifier.size(18.dp))
                    Text("100% 離線 · 零雲端上傳 · 不建立真實身分庫", style = MaterialTheme.typography.labelLarge, color = StatusApproved)
                }
                Text(
                    "• Google ML Kit Face Detection (Bundled 16.1.7) — 僅用於本機匿名人臉數量、位置、眼睛睜閉與外觀分組，絕不上傳雲端或推斷姓名身分。\n" +
                        "• 自研本機 CV 引擎 (dHash / pHash / 128D 特徵向量 / Laplacian 銳利度 / 曝光直方圖分析)\n" +
                        "• AndroidX Room, WorkManager, DataStore, ExifInterface, Coil, Jetpack Compose (Apache 2.0 License)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    trailing: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                trailing?.invoke()
            }
            content()
        }
    }
}

@Composable
private fun TelemetryRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MonoMetricStyle, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun WeightSliderRow(
    label: String,
    normalizedPct: Float,
    rawValue: Float,
    onChange: (Float) -> Unit
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text("${(normalizedPct * 100).toInt()}%", style = MonoMetricStyle, color = AmberGold)
        }
        Slider(
            value = rawValue,
            onValueChange = onChange,
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(thumbColor = AmberGold, activeTrackColor = AmberGold),
            modifier = Modifier.height(30.dp)
        )
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = AmberGold)
        )
    }
}
