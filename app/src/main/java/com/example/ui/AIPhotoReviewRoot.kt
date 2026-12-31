package com.example.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesomeMosaic
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PhotoSizeSelectLarge
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AutoAwesomeMosaic
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PhotoSizeSelectLarge
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.PhotoReviewApp
import com.example.ui.components.CreateProjectDialog
import com.example.ui.components.ImportSourceDialog
import com.example.ui.screens.AiGroupsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ProjectsScreen
import com.example.ui.screens.ReviewScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AIPhotoReviewTheme
import com.example.ui.theme.AmberGold

private data class NavItem(
    val tab: AppTab,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val navItems = listOf(
    NavItem(AppTab.HOME, Icons.Filled.Home, Icons.Outlined.Home),
    NavItem(AppTab.PROJECTS, Icons.Filled.Folder, Icons.Outlined.Folder),
    NavItem(AppTab.GROUPS, Icons.Filled.AutoAwesomeMosaic, Icons.Outlined.AutoAwesomeMosaic),
    NavItem(AppTab.REVIEW, Icons.Filled.PhotoSizeSelectLarge, Icons.Outlined.PhotoSizeSelectLarge),
    NavItem(AppTab.SETTINGS, Icons.Filled.Settings, Icons.Outlined.Settings)
)

@Composable
fun AIPhotoReviewRoot(viewModel: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val app = context.applicationContext as PhotoReviewApp
    val snackbarHostState = remember { SnackbarHostState() }

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val selectedProjectId by viewModel.selectedProjectId.collectAsStateWithLifecycle()
    val activeProject by viewModel.activeProject.collectAsStateWithLifecycle()
    val activePhotos by viewModel.activePhotos.collectAsStateWithLifecycle()
    val activeGroups by viewModel.activeGroups.collectAsStateWithLifecycle()
    val activeTask by viewModel.activeTask.collectAsStateWithLifecycle()
    val latestGlobalTask by viewModel.latestGlobalTask.collectAsStateWithLifecycle()
    val importProgress by viewModel.importProgress.collectAsStateWithLifecycle()
    val totalPhotos by viewModel.globalTotalPhotos.collectAsStateWithLifecycle()
    val pendingReviewCount by viewModel.globalPendingReviewCount.collectAsStateWithLifecycle()
    val recentReviews by viewModel.recentReviews.collectAsStateWithLifecycle()
    val reviewDisplayMode by viewModel.reviewDisplayMode.collectAsStateWithLifecycle()
    val activeGroupFilterId by viewModel.activeGroupFilterId.collectAsStateWithLifecycle()
    val activePhotoIndex by viewModel.activePhotoIndex.collectAsStateWithLifecycle()
    val hardware by viewModel.hardwareSnapshot.collectAsStateWithLifecycle()
    val plan by viewModel.executionPlan.collectAsStateWithLifecycle()
    val benchmark by viewModel.benchmarkSummary.collectAsStateWithLifecycle()
    val isBenchmarkRunning by viewModel.isBenchmarkRunning.collectAsStateWithLifecycle()

    var showCreateProjectDialog by remember { mutableStateOf(false) }
    var importTargetProjectId by remember { mutableStateOf<Long?>(null) }
    var showImportDialog by remember { mutableStateOf(false) }

    // Zero-permission Android Photo Picker (JPG/PNG/WebP batch selection)
    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 500)
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            viewModel.importPhotos(importTargetProjectId, uris)
        }
    }

    // SAF OpenMultipleDocuments (supports DNG/RAW + persistent URI permissions!)
    val safFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            viewModel.importPhotos(importTargetProjectId, uris)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is UiEvent.ShowMessage -> snackbarHostState.showSnackbar(event.text)
                is UiEvent.RequestImport -> {
                    importTargetProjectId = event.projectId
                    showImportDialog = true
                }
                is UiEvent.ShareCsvFile -> {
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        event.file
                    )
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/csv"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, "AI Photo Review 審核報告")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(sendIntent, "匯出 / 分享 CSV 審核報告"))
                }
            }
        }
    }

    AIPhotoReviewTheme(darkTheme = settings.darkMode) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpandedTablet = maxWidth >= 600.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (!isExpandedTablet) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            navItems.forEach { item ->
                                val selected = activeTab == item.tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(item.tab) },
                                    icon = {
                                        Icon(
                                            if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = item.tab.labelZh
                                        )
                                    },
                                    label = { Text(item.tab.labelZh, maxLines = 1) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = AmberGold,
                                        selectedTextColor = AmberGold,
                                        indicatorColor = AmberGold.copy(alpha = 0.16f)
                                    ),
                                    modifier = Modifier.testTag("nav_${item.tab.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (isExpandedTablet) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            navItems.forEach { item ->
                                val selected = activeTab == item.tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(item.tab) },
                                    icon = {
                                        Icon(
                                            if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = item.tab.labelZh
                                        )
                                    },
                                    label = { Text(item.tab.labelZh) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = AmberGold,
                                        selectedTextColor = AmberGold,
                                        indicatorColor = AmberGold.copy(alpha = 0.16f)
                                    )
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        when (activeTab) {
                            AppTab.HOME -> HomeScreen(
                                projects = projects,
                                totalPhotos = totalPhotos,
                                pendingReviewCount = pendingReviewCount,
                                recentReviews = recentReviews,
                                latestTask = latestGlobalTask,
                                importProgress = importProgress,
                                onCreateProject = { showCreateProjectDialog = true },
                                onImportPhotos = {
                                    importTargetProjectId = selectedProjectId
                                    showImportDialog = true
                                },
                                onOpenProject = { id -> viewModel.openProject(id, AppTab.GROUPS) },
                                onOpenReviewItem = { pid, photoId -> viewModel.openPhotoInReview(pid, photoId) },
                                onPauseTask = { pid -> viewModel.pauseAnalysis(pid) },
                                onResumeTask = { pid -> viewModel.startOrResumeAnalysis(pid) },
                                onViewAllProjects = { viewModel.selectTab(AppTab.PROJECTS) }
                            )

                            AppTab.PROJECTS -> ProjectsScreen(
                                projects = projects,
                                selectedProjectId = selectedProjectId,
                                repository = app.container.repository,
                                onCreateProject = { showCreateProjectDialog = true },
                                onOpenProject = { id -> viewModel.openProject(id, AppTab.GROUPS) },
                                onImportToProject = { id ->
                                    importTargetProjectId = id
                                    showImportDialog = true
                                },
                                onRenameProject = viewModel::renameProject,
                                onDeleteProject = viewModel::deleteProject,
                                onExportCsv = viewModel::exportCsv
                            )

                            AppTab.GROUPS -> AiGroupsScreen(
                                project = activeProject,
                                groups = activeGroups,
                                photos = activePhotos,
                                settings = settings,
                                activeTask = activeTask,
                                importProgress = importProgress,
                                onImportPhotos = {
                                    importTargetProjectId = selectedProjectId
                                    showImportDialog = true
                                },
                                onRerunGrouping = viewModel::rerunGrouping,
                                onPauseTask = viewModel::pauseAnalysis,
                                onResumeTask = viewModel::startOrResumeAnalysis,
                                onReviewGroup = viewModel::openGroupInReview,
                                onCreateManualGroup = viewModel::createManualGroup,
                                onMergeGroups = viewModel::mergeGroups,
                                onSplitGroup = viewModel::splitGroup,
                                onMovePhotoToGroup = viewModel::movePhotoToGroup,
                                onRemovePhotoFromGroup = viewModel::removePhotoFromGroup
                            )

                            AppTab.REVIEW -> ReviewScreen(
                                project = activeProject,
                                groups = activeGroups,
                                allPhotos = activePhotos,
                                activeGroupFilterId = activeGroupFilterId,
                                displayMode = reviewDisplayMode,
                                activePhotoIndex = activePhotoIndex,
                                onBack = { viewModel.selectTab(AppTab.GROUPS) },
                                onClearGroupFilter = viewModel::clearGroupFilter,
                                onChangeDisplayMode = viewModel::setReviewDisplayMode,
                                onPhotoIndexChanged = viewModel::setActivePhotoIndex,
                                onSetStatus = viewModel::setReviewStatus,
                                onBatchSetStatus = viewModel::batchSetReviewStatus,
                                onSetRating = viewModel::setRating,
                                onToggleFavorite = viewModel::toggleFavorite,
                                onToggleIssueTag = viewModel::toggleIssueTag,
                                onSaveNote = viewModel::saveNote
                            )

                            AppTab.SETTINGS -> SettingsScreen(
                                settings = settings,
                                hardware = hardware,
                                plan = plan,
                                benchmarkSummary = benchmark,
                                isBenchmarkRunning = isBenchmarkRunning,
                                onSelectAiMode = viewModel::setAiMode,
                                onWeightsChange = viewModel::setWeights,
                                onResetWeights = viewModel::resetWeights,
                                onThresholdChange = viewModel::setSimilarityThreshold,
                                onGpuToggle = viewModel::setGpuEnabled,
                                onThermalToggle = viewModel::setThermalThrottle,
                                onAutoGroupToggle = viewModel::setAutoGroup,
                                onDarkModeToggle = viewModel::setDarkMode,
                                onRefreshHardware = viewModel::refreshHardwareSnapshot,
                                onRunBenchmark = viewModel::runSelfTestBenchmark
                            )
                        }
                    }
                }
            }
        }

        if (showCreateProjectDialog) {
            CreateProjectDialog(
                onDismiss = { showCreateProjectDialog = false },
                onCreate = { name, desc, importNow ->
                    showCreateProjectDialog = false
                    viewModel.createProject(name, desc, importNow)
                }
            )
        }

        if (showImportDialog) {
            ImportSourceDialog(
                onDismiss = { showImportDialog = false },
                onPickFromGallery = {
                    galleryPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onPickFromFilesRaw = {
                    safFilesLauncher.launch(arrayOf("image/*", "application/octet-stream", "*/*"))
                }
            )
        }
    }
}
