package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.data.FirestoreRepository
import com.example.data.LocalWorkspaceStorage
import com.example.export.DocumentExportEngine
import com.example.model.UiState
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.WorkspaceScreen
import com.example.vision.GeminiVisionOcrEngine
import com.example.vision.PageVisionPreprocessor
import com.example.viewmodel.ConversionViewModel
import com.google.firebase.firestore.FirebaseFirestore

enum class AppDestination(val title: String, val icon: ImageVector) {
    DASHBOARD("لوحة التحكم", Icons.Filled.Dashboard),
    WORKSPACE("مساحة العمل", Icons.Filled.DocumentScanner),
    HISTORY("السجل", Icons.Filled.History),
    SETTINGS("الإعدادات", Icons.Filled.Settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScaffold(
    currentUserId: String,
    initialDisplayName: String
) {
    val viewModel: ConversionViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                ConversionViewModel(
                    repository = FirestoreRepository(db),
                    ocrEngine = GeminiVisionOcrEngine(),
                    preprocessor = PageVisionPreprocessor(),
                    localStorage = LocalWorkspaceStorage(app),
                    exportEngine = DocumentExportEngine(),
                    currentUserId = currentUserId,
                    initialDisplayName = initialDisplayName
                )
            }
        }
    )

    var destination by rememberSaveable { mutableStateOf(AppDestination.DASHBOARD) }
    val jobsState by viewModel.jobsState.collectAsStateWithLifecycle()
    val historyState by viewModel.historyState.collectAsStateWithLifecycle()
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val selectedJobId by viewModel.selectedJobId.collectAsStateWithLifecycle()
    val selectedJobPagesState by viewModel.selectedJobPagesState.collectAsStateWithLifecycle()
    val languageHints by viewModel.languageHints.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val isProofreading by viewModel.isProofreading.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusMessage, errorMessage) {
        val msg = errorMessage ?: statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearFeedback()
        }
    }

    if (destination != AppDestination.DASHBOARD) {
        BackHandler {
            destination = AppDestination.DASHBOARD
        }
    }

    val jobs = (jobsState as? UiState.Success)?.data.orEmpty()
    val selectedJob = jobs.firstOrNull { it.id == selectedJobId } ?: jobs.firstOrNull()
    val selectedPages = (selectedJobPagesState as? UiState.Success)?.data.orEmpty()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 720.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        androidx.compose.foundation.layout.Column {
                            Text(
                                text = if (destination == AppDestination.DASHBOARD) {
                                    stringResource(R.string.app_name)
                                } else {
                                    destination.title
                                },
                                fontWeight = FontWeight.Bold
                            )
                            if (destination == AppDestination.DASHBOARD) {
                                Text(
                                    text = stringResource(R.string.developer_credit),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        AppDestination.entries.forEach { item ->
                            NavigationBarItem(
                                selected = destination == item,
                                onClick = {
                                    if (item == AppDestination.WORKSPACE && selectedJobId == null && selectedJob != null) {
                                        viewModel.selectJob(selectedJob.id)
                                    }
                                    destination = item
                                },
                                icon = { Icon(item.icon, contentDescription = item.title) },
                                label = { Text(item.title, maxLines = 1) },
                                modifier = Modifier.testTag("nav_${item.name.lowercase()}")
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
                if (useRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        AppDestination.entries.forEach { item ->
                            NavigationRailItem(
                                selected = destination == item,
                                onClick = {
                                    if (item == AppDestination.WORKSPACE && selectedJobId == null && selectedJob != null) {
                                        viewModel.selectJob(selectedJob.id)
                                    }
                                    destination = item
                                },
                                icon = { Icon(item.icon, contentDescription = item.title) },
                                label = { Text(item.title) },
                                modifier = Modifier.testTag("rail_${item.name.lowercase()}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (destination) {
                        AppDestination.DASHBOARD -> DashboardScreen(
                            viewModel = viewModel,
                            jobsState = jobsState,
                            selectedJobPages = selectedPages,
                            languageHints = languageHints,
                            onOpenWorkspace = { jobId ->
                                viewModel.selectJob(jobId)
                                destination = AppDestination.WORKSPACE
                            }
                        )
                        AppDestination.WORKSPACE -> WorkspaceScreen(
                            job = selectedJob,
                            pagesState = selectedJobPagesState,
                            isProofreading = isProofreading,
                            exportState = exportState,
                            viewModel = viewModel,
                            onBack = { destination = AppDestination.DASHBOARD }
                        )
                        AppDestination.HISTORY -> HistoryScreen(
                            historyState = historyState,
                            onOpenJob = { jobId ->
                                viewModel.selectJob(jobId)
                                destination = AppDestination.WORKSPACE
                            }
                        )
                        AppDestination.SETTINGS -> SettingsScreen(
                            userProfile = userProfile,
                            viewModel = viewModel
                        )
                    }
                }
            }
        }
    }
}
