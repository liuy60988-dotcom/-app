package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.PhotoReviewApp
import com.example.ai.DeviceTelemetry
import com.example.ai.ExecutionPlan
import com.example.ai.HardwareSnapshot
import com.example.data.db.AnalysisTaskEntity
import com.example.data.db.IssueTag
import com.example.data.db.PhotoGroupEntity
import com.example.data.db.PhotoWithDetails
import com.example.data.db.ProjectEntity
import com.example.data.db.ProjectStats
import com.example.data.db.RecentReviewItem
import com.example.data.db.ReviewStatus
import com.example.domain.BenchmarkSummary
import com.example.domain.SelfTestBenchmark
import com.example.settings.AiMode
import com.example.settings.AppSettings
import com.example.settings.SimilarityWeights
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class AppTab(val labelZh: String) {
    HOME("首頁"),
    PROJECTS("專案"),
    GROUPS("AI 分組"),
    REVIEW("審圖"),
    SETTINGS("設定")
}

enum class ReviewDisplayMode(val labelZh: String) {
    SINGLE("單張"),
    GRID("網格"),
    COMPARE_2("雙張比較"),
    COMPARE_4("四張比較")
}

data class ImportProgressState(
    val isImporting: Boolean = false,
    val current: Int = 0,
    val total: Int = 0,
    val currentFileName: String = ""
)

sealed interface UiEvent {
    data class ShowMessage(val text: String) : UiEvent
    data class ShareCsvFile(val file: File) : UiEvent
    data class RequestImport(val projectId: Long) : UiEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as PhotoReviewApp
    private val repo = app.container.repository
    private val settingsRepo = app.container.settingsRepository

    private val _activeTab = MutableStateFlow(AppTab.HOME)
    val activeTab: StateFlow<AppTab> = _activeTab.asStateFlow()

    private val _selectedProjectId = MutableStateFlow<Long?>(null)
    val selectedProjectId: StateFlow<Long?> = _selectedProjectId.asStateFlow()

    private val _reviewDisplayMode = MutableStateFlow(ReviewDisplayMode.SINGLE)
    val reviewDisplayMode: StateFlow<ReviewDisplayMode> = _reviewDisplayMode.asStateFlow()

    private val _activeGroupFilterId = MutableStateFlow<Long?>(null)
    val activeGroupFilterId: StateFlow<Long?> = _activeGroupFilterId.asStateFlow()

    private val _activePhotoIndex = MutableStateFlow(0)
    val activePhotoIndex: StateFlow<Int> = _activePhotoIndex.asStateFlow()

    private val _importProgress = MutableStateFlow(ImportProgressState())
    val importProgress: StateFlow<ImportProgressState> = _importProgress.asStateFlow()

    private val _hardwareSnapshot = MutableStateFlow(
        DeviceTelemetry.captureSnapshot(application, gpuPreferenceEnabled = true)
    )
    val hardwareSnapshot: StateFlow<HardwareSnapshot> = _hardwareSnapshot.asStateFlow()

    private val _benchmarkSummary = MutableStateFlow<BenchmarkSummary?>(null)
    val benchmarkSummary: StateFlow<BenchmarkSummary?> = _benchmarkSummary.asStateFlow()

    private val _isBenchmarkRunning = MutableStateFlow(false)
    val isBenchmarkRunning: StateFlow<Boolean> = _isBenchmarkRunning.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val executionPlan: StateFlow<ExecutionPlan> = combine(settings, _hardwareSnapshot) { s, snap ->
        DeviceTelemetry.buildExecutionPlan(
            requestedMode = s.aiMode,
            snapshot = snap,
            gpuPreferenceEnabled = s.enableGpuAcceleration,
            thermalThrottlingEnabled = s.enableThermalThrottling
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        DeviceTelemetry.buildExecutionPlan(AiMode.BALANCED, _hardwareSnapshot.value, true, true)
    )

    val projects: StateFlow<List<ProjectEntity>> = repo.allProjects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val globalTotalPhotos: StateFlow<Int> = repo.globalTotalPhotos
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val globalPendingReviewCount: StateFlow<Int> = repo.globalPendingReviewCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val recentReviews: StateFlow<List<RecentReviewItem>> = repo.recentReviews
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val latestGlobalTask: StateFlow<AnalysisTaskEntity?> = repo.latestGlobalTask
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val activeProject: StateFlow<ProjectEntity?> = _selectedProjectId
        .flatMapLatest { id -> if (id != null) repo.observeProjectById(id) else flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val activePhotos: StateFlow<List<PhotoWithDetails>> = _selectedProjectId
        .flatMapLatest { id -> if (id != null) repo.observePhotosWithDetails(id) else flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeGroups: StateFlow<List<PhotoGroupEntity>> = _selectedProjectId
        .flatMapLatest { id -> if (id != null) repo.observeGroupsForProject(id) else flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeStats: StateFlow<ProjectStats?> = _selectedProjectId
        .flatMapLatest { id -> if (id != null) repo.observeProjectStats(id) else flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val activeTask: StateFlow<AnalysisTaskEntity?> = _selectedProjectId
        .flatMapLatest { id -> if (id != null) repo.observeLatestTaskForProject(id) else flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    init {
        viewModelScope.launch {
            projects.collect { list ->
                if (_selectedProjectId.value == null && list.isNotEmpty()) {
                    _selectedProjectId.value = list.first().id
                } else if (_selectedProjectId.value != null && list.none { it.id == _selectedProjectId.value }) {
                    _selectedProjectId.value = list.firstOrNull()?.id
                }
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _activeTab.value = tab
    }

    fun openProject(projectId: Long, targetTab: AppTab = AppTab.GROUPS) {
        _selectedProjectId.value = projectId
        _activeGroupFilterId.value = null
        _activePhotoIndex.value = 0
        _activeTab.value = targetTab
    }

    fun openPhotoInReview(projectId: Long, photoId: Long) {
        _selectedProjectId.value = projectId
        _activeGroupFilterId.value = null
        _reviewDisplayMode.value = ReviewDisplayMode.SINGLE
        _activeTab.value = AppTab.REVIEW
        viewModelScope.launch {
            val list = activePhotos.value
            val idx = list.indexOfFirst { it.photo.id == photoId }
            if (idx >= 0) _activePhotoIndex.value = idx
        }
    }

    fun openGroupInReview(groupId: Long, mode: ReviewDisplayMode = ReviewDisplayMode.SINGLE) {
        _activeGroupFilterId.value = groupId
        _activePhotoIndex.value = 0
        _reviewDisplayMode.value = mode
        _activeTab.value = AppTab.REVIEW
    }

    fun clearGroupFilter() {
        _activeGroupFilterId.value = null
        _activePhotoIndex.value = 0
    }

    fun setReviewDisplayMode(mode: ReviewDisplayMode) {
        _reviewDisplayMode.value = mode
    }

    fun setActivePhotoIndex(index: Int) {
        _activePhotoIndex.value = index.coerceAtLeast(0)
    }

    fun createProject(name: String, description: String = "", promptImportAfter: Boolean = false) {
        viewModelScope.launch {
            val id = repo.createProject(name, description)
            _selectedProjectId.value = id
            _activeGroupFilterId.value = null
            _events.emit(UiEvent.ShowMessage("已建立專案「${name.trim().ifBlank { "未命名拍攝專案" }}」"))
            if (promptImportAfter) {
                _events.emit(UiEvent.RequestImport(id))
            }
        }
    }

    fun renameProject(projectId: Long, newName: String) {
        viewModelScope.launch {
            repo.renameProject(projectId, newName)
            _events.emit(UiEvent.ShowMessage("已更新專案名稱"))
        }
    }

    fun deleteProject(projectId: Long) {
        viewModelScope.launch {
            repo.deleteProject(projectId)
            _events.emit(UiEvent.ShowMessage("已刪除專案"))
        }
    }

    fun importPhotos(projectId: Long?, uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val targetProjectId = projectId ?: _selectedProjectId.value ?: repo.createProject("拍攝專案")
            _selectedProjectId.value = targetProjectId
            _importProgress.value = ImportProgressState(isImporting = true, current = 0, total = uris.size)
            val summary = repo.importPhotos(targetProjectId, uris) { cur, total, name ->
                _importProgress.value = ImportProgressState(
                    isImporting = true,
                    current = cur,
                    total = total,
                    currentFileName = name
                )
            }
            _importProgress.value = ImportProgressState(isImporting = false)

            val parts = mutableListOf<String>()
            parts += "成功匯入 ${summary.importedCount} 張"
            if (summary.duplicateSkippedCount > 0) parts += "略過重複 ${summary.duplicateSkippedCount} 張"
            if (summary.errorCount > 0) parts += "解碼失敗 ${summary.errorCount} 張"
            _events.emit(UiEvent.ShowMessage(parts.joinToString("、")))

            if (summary.importedCount > 0) {
                repo.startOrResumeAnalysis(targetProjectId)
                _activeTab.value = AppTab.GROUPS
            }
        }
    }

    fun startOrResumeAnalysis(projectId: Long) {
        repo.startOrResumeAnalysis(projectId)
        _events.tryEmit(UiEvent.ShowMessage("已啟動本機離線 AI 分析工作"))
    }

    fun pauseAnalysis(projectId: Long) {
        viewModelScope.launch {
            repo.pauseAnalysis(projectId)
            _events.emit(UiEvent.ShowMessage("已暫停 AI 分析，可隨時繼續"))
        }
    }

    fun rerunGrouping() {
        val pid = _selectedProjectId.value ?: return
        val s = settings.value
        viewModelScope.launch {
            repo.runAutoGrouping(pid, s.weights, s.similarityThreshold)
            _events.emit(UiEvent.ShowMessage("已依目前權重與門檻重新完成自動分組"))
        }
    }

    fun createManualGroup(name: String, photoIds: List<Long>) {
        val pid = _selectedProjectId.value ?: return
        viewModelScope.launch {
            repo.createManualGroup(pid, name, photoIds)
            _events.emit(UiEvent.ShowMessage("已建立群組"))
        }
    }

    fun mergeGroups(sourceGroupId: Long, targetGroupId: Long) {
        val pid = _selectedProjectId.value ?: return
        viewModelScope.launch {
            repo.mergeGroups(pid, sourceGroupId, targetGroupId)
            _events.emit(UiEvent.ShowMessage("已合併群組"))
        }
    }

    fun splitGroup(groupId: Long, photoIdsToSplitOut: List<Long>) {
        val pid = _selectedProjectId.value ?: return
        viewModelScope.launch {
            repo.splitGroup(pid, groupId, photoIdsToSplitOut)
            _events.emit(UiEvent.ShowMessage("已拆分為新群組"))
        }
    }

    fun movePhotoToGroup(photoId: Long, targetGroupId: Long) {
        val pid = _selectedProjectId.value ?: return
        viewModelScope.launch {
            repo.movePhotoToGroup(pid, photoId, targetGroupId)
            _events.emit(UiEvent.ShowMessage("已移動照片至目標群組"))
        }
    }

    fun removePhotoFromGroup(photoId: Long) {
        val pid = _selectedProjectId.value ?: return
        viewModelScope.launch {
            repo.removePhotoFromGroup(pid, photoId)
            _events.emit(UiEvent.ShowMessage("已移出群組至待分類區"))
        }
    }

    fun setReviewStatus(photoId: Long, status: ReviewStatus) {
        val pid = _selectedProjectId.value ?: return
        viewModelScope.launch { repo.setReviewStatus(photoId, pid, status) }
    }

    fun batchSetReviewStatus(photoIds: List<Long>, status: ReviewStatus) {
        val pid = _selectedProjectId.value ?: return
        viewModelScope.launch {
            repo.batchSetReviewStatus(photoIds, pid, status)
            _events.emit(UiEvent.ShowMessage("已批次標記 ${photoIds.size} 張為「${status.labelZh}」"))
        }
    }

    fun setRating(photoId: Long, rating: Int) {
        val pid = _selectedProjectId.value ?: return
        viewModelScope.launch { repo.setRating(photoId, pid, rating) }
    }

    fun toggleFavorite(photoId: Long) {
        val pid = _selectedProjectId.value ?: return
        viewModelScope.launch { repo.toggleFavorite(photoId, pid) }
    }

    fun toggleIssueTag(photoId: Long, tag: IssueTag) {
        val pid = _selectedProjectId.value ?: return
        viewModelScope.launch { repo.toggleIssueTag(photoId, pid, tag) }
    }

    fun saveNote(photoId: Long, note: String) {
        val pid = _selectedProjectId.value ?: return
        viewModelScope.launch {
            repo.saveNote(photoId, pid, note)
            _events.emit(UiEvent.ShowMessage("已儲存備註"))
        }
    }

    fun exportCsv(projectId: Long) {
        viewModelScope.launch {
            val file = repo.exportProjectCsvToCache(projectId)
            if (file != null) {
                _events.emit(UiEvent.ShareCsvFile(file))
            } else {
                _events.emit(UiEvent.ShowMessage("匯出失敗：找不到專案資料"))
            }
        }
    }

    // Settings updates
    fun refreshHardwareSnapshot() {
        _hardwareSnapshot.value = DeviceTelemetry.captureSnapshot(getApplication(), settings.value.enableGpuAcceleration)
    }

    fun setAiMode(mode: AiMode) = viewModelScope.launch { settingsRepo.setAiMode(mode) }
    fun setWeights(weights: SimilarityWeights) = viewModelScope.launch { settingsRepo.setWeights(weights) }
    fun resetWeights() = viewModelScope.launch {
        settingsRepo.resetWeightsToDefault()
        _events.emit(UiEvent.ShowMessage("已重設為預設權重 (15/20/25/40%)"))
    }
    fun setSimilarityThreshold(value: Float) = viewModelScope.launch { settingsRepo.setSimilarityThreshold(value) }
    fun setGpuEnabled(enabled: Boolean) = viewModelScope.launch {
        settingsRepo.setGpuEnabled(enabled)
        _hardwareSnapshot.value = DeviceTelemetry.captureSnapshot(getApplication(), enabled)
    }
    fun setThermalThrottle(enabled: Boolean) = viewModelScope.launch { settingsRepo.setThermalThrottlingEnabled(enabled) }
    fun setAutoGroup(enabled: Boolean) = viewModelScope.launch { settingsRepo.setAutoGroupAfterAnalysis(enabled) }
    fun setDarkMode(enabled: Boolean) = viewModelScope.launch { settingsRepo.setDarkMode(enabled) }

    fun runSelfTestBenchmark() {
        if (_isBenchmarkRunning.value) return
        viewModelScope.launch {
            _isBenchmarkRunning.value = true
            val result = withContext(Dispatchers.Default) {
                SelfTestBenchmark.run(settings.value.weights, settings.value.similarityThreshold)
            }
            _benchmarkSummary.value = result
            _isBenchmarkRunning.value = false
        }
    }

    suspend fun loadProjectStatsOnce(projectId: Long): ProjectStats? {
        return repo.observeProjectStats(projectId).let { flow ->
            var latest: ProjectStats? = null
            flow.collect { latest = it; throw StopCollect() }
            latest
        }
    }

    private class StopCollect : Throwable()
}
