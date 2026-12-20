package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.PitchEngineMode
import com.example.ui.AnalysisMode
import com.example.ui.MakamViewModel
import com.example.ui.components.PostPerformanceFeedbackDialog
import com.example.ui.components.SessionSummaryDialog
import com.example.ui.screens.BatchAnalysisScreen
import com.example.ui.screens.HistorySettingsScreen
import com.example.ui.screens.ListenScreen
import com.example.ui.screens.MakamDbScreen
import com.example.ui.screens.TeachScreen
import com.example.ui.theme.BrassGold
import com.example.ui.theme.BrassGoldContainer
import com.example.ui.theme.MakamTheme
import com.example.ui.theme.MutedStoneText
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh

private enum class AppTab(
    val route: String,
    val labelRes: Int,
    val iconSelected: ImageVector,
    val iconUnselected: ImageVector
) {
    LISTEN("listen", R.string.nav_listen, Icons.Rounded.GraphicEq, Icons.Outlined.GraphicEq),
    BATCH("batch", R.string.nav_batch, Icons.Rounded.Analytics, Icons.Outlined.Analytics),
    TEACH("teach", R.string.nav_teach, Icons.Rounded.School, Icons.Outlined.School),
    MAKAMS("makams", R.string.nav_makams, Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic),
    HISTORY("history", R.string.nav_history, Icons.Rounded.History, Icons.Outlined.History)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MakamTheme {
                MakamAppRoot()
            }
        }
    }
}

@Composable
private fun MakamAppRoot(vm: MakamViewModel = viewModel()) {
    val context = LocalContext.current
    val view = LocalView.current
    var currentTab by remember { mutableStateOf(AppTab.LISTEN) }
    val liveState by vm.liveState.collectAsStateWithLifecycle()
    val batchState by vm.batchState.collectAsStateWithLifecycle()
    val playbackState by vm.playbackState.collectAsStateWithLifecycle()
    val filePlayerState by vm.filePlayerState.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val makams by vm.makams.collectAsStateWithLifecycle()
    val personalTemplates by vm.personalTemplates.collectAsStateWithLifecycle()
    val learningEvents by vm.learningEvents.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val pendingFeedback by vm.pendingFeedback.collectAsStateWithLifecycle()
    val lastSummary by vm.lastSummary.collectAsStateWithLifecycle()

    // Keep screen awake during live performance, teaching, calibration, or drone/seyir playback
    val shouldKeepAwake = liveState.mode != AnalysisMode.IDLE ||
        playbackState.isDroneActive ||
        playbackState.isPlayingSeyir ||
        filePlayerState.isPlaying
    DisposableEffect(shouldKeepAwake) {
        view.keepScreenOn = shouldKeepAwake
        onDispose { view.keepScreenOn = false }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    var showPermissionRationale by remember { mutableStateOf(false) }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (!granted) {
            showPermissionRationale = true
        } else if (currentTab == AppTab.LISTEN) {
            vm.startLiveMic()
        } else if (currentTab == AppTab.BATCH) {
            vm.startBatchAnalysis()
        }
    }

    val audioFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            var displayName: String? = null
            try {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) displayName = cursor.getString(0)
                    }
            } catch (_: Exception) {
            }
            vm.analyzeAudioFile(uri, displayName)
        }
    }

    var pendingExportJson by remember { mutableStateOf("") }
    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null && pendingExportJson.isNotEmpty()) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(pendingExportJson.toByteArray(Charsets.UTF_8))
                }
            } catch (_: Exception) {
            }
        }
    }

    val importMakamsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val json = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.use { it.readText() } ?: ""
                if (json.isNotBlank()) vm.importMakamsJson(json)
            } catch (_: Exception) {
            }
        }
    }

    if (currentTab != AppTab.LISTEN) {
        BackHandler { currentTab = AppTab.LISTEN }
    }

    LaunchedEffect(liveState.statusToast) {
        val msg = liveState.statusToast ?: return@LaunchedEffect
        val hasUndo = liveState.pendingUndoEvent != null
        val res = snackbarHostState.showSnackbar(
            message = msg,
            actionLabel = if (hasUndo) context.getString(R.string.action_undo) else null,
            duration = if (hasUndo) SnackbarDuration.Long else SnackbarDuration.Short
        )
        if (res == SnackbarResult.ActionPerformed && hasUndo) {
            vm.undoDeleteLearningEvent()
        } else {
            vm.clearToast()
        }
    }

    val engineBadge = if (settings.pitchEngineMode == PitchEngineMode.HARMONIC_INSTRUMENT) {
        "Harmonik · Lokal"
    } else {
        "pYIN · Lokal"
    }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.navigationBars,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar(
                containerColor = ObsidianSurface,
                windowInsets = WindowInsets.navigationBars
            ) {
                AppTab.entries.forEach { tab ->
                    val selected = currentTab == tab
                    NavigationBarItem(
                        selected = selected,
                        onClick = { currentTab = tab },
                        icon = {
                            Icon(
                                imageVector = if (selected) tab.iconSelected else tab.iconUnselected,
                                contentDescription = stringResource(tab.labelRes)
                            )
                        },
                        label = {
                            Text(
                                text = stringResource(tab.labelRes),
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = BrassGold,
                            selectedTextColor = BrassGold,
                            indicatorColor = BrassGoldContainer,
                            unselectedIconColor = MutedStoneText,
                            unselectedTextColor = MutedStoneText
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(innerPadding)
        ) {
            when (currentTab) {
                AppTab.LISTEN -> ListenScreen(
                    state = liveState,
                    filePlayerState = filePlayerState,
                    makams = makams,
                    personalTemplates = personalTemplates,
                    hasMicPermission = hasMicPermission,
                    engineLabel = engineBadge,
                    activeInstrumentLabel = settings.synth.instrument.label,
                    analysisProfile = settings.analysisProfile,
                    onSelectAnalysisProfile = { vm.selectAnalysisProfile(it) },
                    sustainMode = settings.sustainFilterMode,
                    onSelectSustainMode = { vm.selectSustainFilterMode(it) },
                    onToggleMic = {
                        if (liveState.mode == AnalysisMode.LIVE_MIC || liveState.mode == AnalysisMode.FILE_ANALYSIS) {
                            vm.stopCurrentSession(openFeedback = true)
                        } else {
                            vm.startLiveMic()
                        }
                    },
                    onPickFile = { audioFileLauncher.launch(arrayOf("audio/*")) },
                    onRequestMicPermission = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    onToggleDrone = { m -> vm.toggleDrone(m) },
                    onPlaySampleSeyir = { m -> vm.playSampleSeyir(m) },
                    onToggleFilePlay = { vm.toggleFilePlayPause() },
                    onSeekFile = { ms -> vm.seekFileTo(ms) },
                    onCloseFilePlayer = { vm.closeFilePlayer() }
                )

                AppTab.BATCH -> BatchAnalysisScreen(
                    state = batchState,
                    makams = makams,
                    analysisProfile = settings.analysisProfile,
                    sustainMode = settings.sustainFilterMode,
                    onSelectSustainMode = { vm.selectSustainFilterMode(it) },
                    hasMicPermission = hasMicPermission,
                    onRequestMicPermission = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    onStartRecording = { vm.startBatchAnalysis() },
                    onStopAndAnalyze = { vm.stopAndAnalyzeBatch() },
                    onCancelRecording = { vm.cancelBatchAnalysis() },
                    onResetToIdle = { vm.resetBatchToIdle() },
                    onConfirmMakam = { makam, tonicKoma -> vm.confirmBatchResult(makam, tonicKoma) }
                )

                AppTab.TEACH -> TeachScreen(
                    state = liveState,
                    settings = settings,
                    makams = makams,
                    personalTemplates = personalTemplates,
                    hasMicPermission = hasMicPermission,
                    onRequestMicPermission = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    onStartTeach = { m, goal -> vm.startTeachMode(m, goal) },
                    onFinishTeach = { vm.finishTeachModeAndSave() },
                    onStartCalibration = { vm.startCalibration20s() },
                    onStopAny = { vm.stopCurrentSession(openFeedback = false) },
                    onResetCalibration = { vm.resetCalibration() },
                    onCreateCustomMakam = { name, cb -> vm.createNewCustomMakam(name, cb) }
                )

                AppTab.MAKAMS -> MakamDbScreen(
                    makams = makams,
                    personalTemplates = personalTemplates,
                    synthSettings = settings.synth,
                    playbackState = playbackState,
                    referenceA4Hz = settings.referenceA4Hz,
                    ahenkOffsetKoma = settings.ahenk.offsetKoma,
                    onSelectInstrument = { vm.selectInstrument(it) },
                    onUpdateSynth = { vm.updateSynthSettings(it) },
                    onStopSeyir = { vm.stopSampleSeyir() },
                    onStartKeyboard = { vm.startKeyboard() },
                    onStopKeyboard = { vm.stopKeyboard() },
                    onKeyPress = { m, relKoma, isSlide -> vm.playKeyboardNote(m, relKoma, isSlide) },
                    onKeyRelease = { relKoma -> vm.releaseKeyboardNote(relKoma) },
                    onToggleDrone = { m -> vm.toggleDrone(m) },
                    onSaveMakam = { vm.saveMakam(it) },
                    onDeleteCustomMakam = { vm.deleteCustomMakam(it) },
                    onCreateCustomMakam = { name -> vm.createNewCustomMakam(name) {} },
                    onPlaySampleSeyir = { m -> vm.playSampleSeyir(m) },
                    onApplySuggestedWeights = { m -> vm.applySuggestedWeightsForMakam(m) },
                    onExportJson = {
                        pendingExportJson = vm.exportMakamsJson()
                        exportJsonLauncher.launch("makamlar.json")
                    },
                    onImportJson = {
                        importMakamsLauncher.launch(arrayOf("application/json", "text/*"))
                    }
                )

                AppTab.HISTORY -> HistorySettingsScreen(
                    settings = settings,
                    sessions = sessions,
                    personalTemplates = personalTemplates,
                    learningEvents = learningEvents,
                    onUpdateSettings = { vm.updateSettings(it) },
                    onDeleteSession = { vm.deleteSession(it) },
                    onDeleteLearningEvent = { vm.deleteLearningEventWithUndo(it) },
                    onClearAllLearning = { vm.clearAllLearning() },
                    onResetDefaultMakams = { vm.resetDefaultMakams() },
                    onExportSessionsJson = {
                        pendingExportJson = vm.exportSessionsJson()
                        exportJsonLauncher.launch("makam_oturumlar.json")
                    },
                    onExportLearningJson = {
                        pendingExportJson = vm.exportLearningJson()
                        exportJsonLauncher.launch("makam_ogrenme.json")
                    }
                )
            }
        }
    }

    liveState.errorMessage?.let { err ->
        AlertDialog(
            onDismissRequest = { vm.clearError() },
            containerColor = ObsidianSurfaceHigh,
            title = { Text("Ses Analiz Hatası") },
            text = { Text(err) },
            confirmButton = { Button(onClick = { vm.clearError() }) { Text("Tamam") } }
        )
    }

    if (showPermissionRationale) {
        AlertDialog(
            onDismissRequest = { showPermissionRationale = false },
            containerColor = ObsidianSurfaceHigh,
            title = { Text(stringResource(R.string.mic_permission_title)) },
            text = { Text(stringResource(R.string.mic_permission_desc)) },
            confirmButton = {
                Button(onClick = {
                    showPermissionRationale = false
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }) { Text(stringResource(R.string.mic_permission_grant)) }
            },
            dismissButton = {
                TextButton(onClick = { showPermissionRationale = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    pendingFeedback?.let { fb ->
        PostPerformanceFeedbackDialog(
            feedback = fb,
            makams = makams,
            onSubmit = { decisions -> vm.submitFeedback(decisions) },
            onCreateCustomMakam = { name, cb -> vm.createNewCustomMakam(name, cb) },
            onSkip = { vm.skipFeedback() }
        )
    }

    lastSummary?.let { summary ->
        SessionSummaryDialog(
            summary = summary,
            onDismiss = { vm.dismissSummary() }
        )
    }
}
