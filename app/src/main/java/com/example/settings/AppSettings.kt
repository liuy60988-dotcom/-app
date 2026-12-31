package com.example.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "ai_photo_review_settings")

enum class AiMode(
    val labelZh: String,
    val descriptionZh: String,
    val targetResolutionPx: Int,
    val maxConcurrency: Int
) {
    FAST(
        labelZh = "快速模式",
        descriptionZh = "低解析度極速分析，適合數千張初篩與省電",
        targetResolutionPx = 256,
        maxConcurrency = 3
    ),
    BALANCED(
        labelZh = "平衡模式",
        descriptionZh = "預設推薦，兼顧分組準確率與執行效能",
        targetResolutionPx = 384,
        maxConcurrency = 2
    ),
    HIGH_PRECISION(
        labelZh = "高精度模式",
        descriptionZh = "高解析度細節、臉部與清晰度精準檢測",
        targetResolutionPx = 512,
        maxConcurrency = 1
    );

    companion object {
        fun fromName(name: String?): AiMode = entries.firstOrNull { it.name == name } ?: BALANCED
    }
}

data class SimilarityWeights(
    val timeWeight: Float = 0.15f,
    val sceneWeight: Float = 0.20f,
    val personWeight: Float = 0.25f,
    val visualWeight: Float = 0.40f
) {
    fun normalized(): SimilarityWeights {
        val sum = (timeWeight + sceneWeight + personWeight + visualWeight).coerceAtLeast(0.001f)
        return SimilarityWeights(
            timeWeight = timeWeight / sum,
            sceneWeight = sceneWeight / sum,
            personWeight = personWeight / sum,
            visualWeight = visualWeight / sum
        )
    }
}

data class AppSettings(
    val aiMode: AiMode = AiMode.BALANCED,
    val weights: SimilarityWeights = SimilarityWeights(),
    val similarityThreshold: Float = 0.62f,
    val enableGpuAcceleration: Boolean = true,
    val enableThermalThrottling: Boolean = true,
    val autoGroupAfterAnalysis: Boolean = true,
    val darkMode: Boolean = true
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val AI_MODE = stringPreferencesKey("ai_mode")
        val WEIGHT_TIME = floatPreferencesKey("weight_time")
        val WEIGHT_SCENE = floatPreferencesKey("weight_scene")
        val WEIGHT_PERSON = floatPreferencesKey("weight_person")
        val WEIGHT_VISUAL = floatPreferencesKey("weight_visual")
        val SIMILARITY_THRESHOLD = floatPreferencesKey("similarity_threshold")
        val ENABLE_GPU = booleanPreferencesKey("enable_gpu")
        val ENABLE_THERMAL_THROTTLE = booleanPreferencesKey("enable_thermal_throttle")
        val AUTO_GROUP = booleanPreferencesKey("auto_group")
        val DARK_MODE = booleanPreferencesKey("dark_mode")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            aiMode = AiMode.fromName(prefs[Keys.AI_MODE]),
            weights = SimilarityWeights(
                timeWeight = prefs[Keys.WEIGHT_TIME] ?: 0.15f,
                sceneWeight = prefs[Keys.WEIGHT_SCENE] ?: 0.20f,
                personWeight = prefs[Keys.WEIGHT_PERSON] ?: 0.25f,
                visualWeight = prefs[Keys.WEIGHT_VISUAL] ?: 0.40f
            ),
            similarityThreshold = prefs[Keys.SIMILARITY_THRESHOLD] ?: 0.62f,
            enableGpuAcceleration = prefs[Keys.ENABLE_GPU] ?: true,
            enableThermalThrottling = prefs[Keys.ENABLE_THERMAL_THROTTLE] ?: true,
            autoGroupAfterAnalysis = prefs[Keys.AUTO_GROUP] ?: true,
            darkMode = prefs[Keys.DARK_MODE] ?: true
        )
    }

    suspend fun setAiMode(mode: AiMode) {
        context.settingsDataStore.edit { it[Keys.AI_MODE] = mode.name }
    }

    suspend fun setWeights(weights: SimilarityWeights) {
        context.settingsDataStore.edit {
            it[Keys.WEIGHT_TIME] = weights.timeWeight.coerceIn(0f, 1f)
            it[Keys.WEIGHT_SCENE] = weights.sceneWeight.coerceIn(0f, 1f)
            it[Keys.WEIGHT_PERSON] = weights.personWeight.coerceIn(0f, 1f)
            it[Keys.WEIGHT_VISUAL] = weights.visualWeight.coerceIn(0f, 1f)
        }
    }

    suspend fun resetWeightsToDefault() {
        setWeights(SimilarityWeights())
        setSimilarityThreshold(0.62f)
    }

    suspend fun setSimilarityThreshold(threshold: Float) {
        context.settingsDataStore.edit {
            it[Keys.SIMILARITY_THRESHOLD] = threshold.coerceIn(0.30f, 0.92f)
        }
    }

    suspend fun setGpuEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.ENABLE_GPU] = enabled }
    }

    suspend fun setThermalThrottlingEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.ENABLE_THERMAL_THROTTLE] = enabled }
    }

    suspend fun setAutoGroupAfterAnalysis(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_GROUP] = enabled }
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.DARK_MODE] = enabled }
    }
}
