package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AnalysisProfile
import com.example.data.BatchAnalysisReport
import com.example.data.BatchNoteStat
import com.example.data.BatchPhase
import com.example.data.BatchUiState
import com.example.data.Makam
import com.example.data.MakamCandidate
import com.example.data.SustainFilterMode
import com.example.data.formatDurationMmSs
import com.example.ui.theme.AnatolianRose
import com.example.ui.theme.AnatolianRoseContainer
import com.example.ui.theme.BrassGold
import com.example.ui.theme.BrassGoldBright
import com.example.ui.theme.BrassGoldContainer
import com.example.ui.theme.DimSlateText
import com.example.ui.theme.EmeraldConfirm
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.IznikContainer
import com.example.ui.theme.IznikTurquoise
import com.example.ui.theme.MutedStoneText
import com.example.ui.theme.ObsidianOutlineSubtle
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.OnBrassGold
import com.example.ui.theme.ParchmentText
import java.util.Locale

@Composable
fun BatchAnalysisScreen(
    state: BatchUiState,
    makams: List<Makam>,
    analysisProfile: AnalysisProfile,
    sustainMode: SustainFilterMode,
    onSelectSustainMode: (SustainFilterMode) -> Unit,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onStartRecording: () -> Unit,
    onStopAndAnalyze: () -> Unit,
    onCancelRecording: () -> Unit,
    onResetToIdle: () -> Unit,
    onConfirmMakam: (Makam, Int?) -> Unit,
    modifier: Modifier = Modifier
) {
    var showMakamPicker by remember { mutableStateOf(false) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        AnimatedContent(
            targetState = state.phase,
            transitionSpec = {
                fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) togetherWith
                    fadeOut(tween(140))
            },
            label = "batch_phase_transition",
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
        ) { phase ->
            when (phase) {
                BatchPhase.IDLE -> BatchIdleContent(
                    analysisProfile = analysisProfile,
                    sustainMode = sustainMode,
                    onSelectSustainMode = onSelectSustainMode,
                    hasMicPermission = hasMicPermission,
                    errorHint = state.errorHint,
                    onStart = {
                        if (hasMicPermission) onStartRecording() else onRequestMicPermission()
                    }
                )

                BatchPhase.RECORDING -> BatchRecordingContent(
                    state = state,
                    onStopAndAnalyze = onStopAndAnalyze,
                    onCancel = onCancelRecording
                )

                BatchPhase.ANALYZING -> BatchAnalyzingContent()

                BatchPhase.RESULT -> {
                    val report = state.report
                    if (report != null) {
                        BatchResultContent(
                            report = report,
                            isSaved = state.isSavedToLearning,
                            savedMakamName = state.savedMakamName,
                            onConfirmCandidate = { cand ->
                                onConfirmMakam(cand.makam, cand.tonicKoma)
                            },
                            onPickOtherMakam = { showMakamPicker = true },
                            onNewRecording = {
                                if (hasMicPermission) onStartRecording() else onRequestMicPermission()
                            },
                            onBackToIdle = onResetToIdle
                        )
                    } else {
                        BatchIdleContent(
                            analysisProfile = analysisProfile,
                            sustainMode = sustainMode,
                            onSelectSustainMode = onSelectSustainMode,
                            hasMicPermission = hasMicPermission,
                            errorHint = null,
                            onStart = {
                                if (hasMicPermission) onStartRecording() else onRequestMicPermission()
                            }
                        )
                    }
                }
            }
        }
    }

    if (showMakamPicker) {
        BatchMakamPickerDialog(
            makams = makams,
            onDismiss = { showMakamPicker = false },
            onSelect = { makam ->
                showMakamPicker = false
                onConfirmMakam(makam, null)
            }
        )
    }
}

@Composable
private fun BatchIdleContent(
    analysisProfile: AnalysisProfile,
    sustainMode: SustainFilterMode,
    onSelectSustainMode: (SustainFilterMode) -> Unit,
    hasMicPermission: Boolean,
    errorHint: String?,
    onStart: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.batch_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = ParchmentText,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.batch_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedStoneText
                )
            }
        }

        if (!errorHint.isNullOrBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = AnatolianRoseContainer,
                    border = androidx.compose.foundation.BorderStroke(1.dp, AnatolianRose.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = AnatolianRose,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = errorHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = ParchmentText
                        )
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = ObsidianSurface,
                border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianOutlineSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .background(
                            Brush.radialGradient(
                                colors = listOf(BrassGoldContainer.copy(alpha = 0.55f), Color.Transparent),
                                radius = 560f
                            )
                        )
                        .padding(24.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(CircleShape)
                                .background(BrassGoldContainer)
                                .border(1.5.dp, BrassGold.copy(alpha = 0.5f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Analytics,
                                contentDescription = stringResource(R.string.batch_title),
                                tint = BrassGoldBright,
                                modifier = Modifier.size(36.dp)
                            )
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Dinle, Biriktir, Bütüncül Çözümle",
                                style = MaterialTheme.typography.titleMedium,
                                color = ParchmentText,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Örnek: 10–20 sn ezan veya mırıldanma okuyun. Nefes araları ve kısa süslemeler ayıklanır; bitirdiğinizde toplu analiz ile dinamik tahmin yan yana karşılaştırılır.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MutedStoneText,
                                textAlign = TextAlign.Center
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BatchInfoChip(
                                icon = Icons.Rounded.Air,
                                label = "Nefes · 280 ms",
                                tint = IznikTurquoise,
                                container = IznikContainer
                            )
                            BatchInfoChip(
                                icon = Icons.Rounded.GraphicEq,
                                label = "Dinamik: ${analysisProfile.label}",
                                tint = BrassGoldBright,
                                container = BrassGoldContainer
                            )
                        }

                        // Compact Asma Kalış (Sustain Filter) selector
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Asma Kalış (Nağme Eleme)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MutedStoneText
                                )
                                Text(
                                    text = sustainMode.shortDesc,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IznikTurquoise
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SustainFilterMode.entries.forEach { mode ->
                                    val selected = sustainMode == mode
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onSelectSustainMode(mode) },
                                        label = {
                                            Text(
                                                text = mode.label,
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                                ),
                                                maxLines = 1
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = IznikContainer,
                                            selectedLabelColor = IznikTurquoise
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("batch_sustain_chip_${mode.name.lowercase()}")
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = onStart,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BrassGold,
                                contentColor = OnBrassGold
                            ),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 54.dp)
                                .testTag("batch_start_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (hasMicPermission) stringResource(R.string.batch_start_recording)
                                else stringResource(R.string.mic_permission_grant),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ObsidianSurface,
                border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianOutlineSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Nasıl Çalışır?",
                        style = MaterialTheme.typography.titleSmall,
                        color = BrassGoldBright,
                        fontWeight = FontWeight.SemiBold
                    )
                    HowItWorksRow(
                        icon = Icons.Rounded.Air,
                        title = "Nefes ve susma ayrıştırma",
                        desc = "Cümle aralarındaki duraksamalar ayrılır ve durak perdeleri özel olarak ağırlıklandırılır."
                    )
                    HowItWorksRow(
                        icon = Icons.Rounded.MusicNote,
                        title = "Süsleme filtreleme & nota birleştirme",
                        desc = "120 ms altındaki kısa geçiş çarpmaları elenir; kararlı notaların gerçek süresi hesaplanır."
                    )
                    HowItWorksRow(
                        icon = Icons.AutoMirrored.Rounded.CompareArrows,
                        title = "Canlı tahminle adil karşılaştırma",
                        desc = "Aynı kayıt eşzamanlı olarak dinamik motora da gönderilir ve sonuçta iki tahmin kıyaslanır."
                    )
                }
            }
        }
    }
}

@Composable
private fun BatchRecordingContent(
    state: BatchUiState,
    onStopAndAnalyze: () -> Unit,
    onCancel: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "batch_pulse")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(tween(950), RepeatMode.Reverse),
        label = "pulse_scale"
    )
    val level = ((state.currentRmsDb + 58.0) / 48.0).toFloat().coerceIn(0.04f, 1f)
    val canAnalyzeNow = state.voicedMs >= 2000L

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.batch_title),
                style = MaterialTheme.typography.titleLarge,
                color = ParchmentText,
                fontWeight = FontWeight.Bold
            )
            Surface(
                shape = RoundedCornerShape(99.dp),
                color = if (state.isBreathPause) BrassGoldContainer else EmeraldContainer,
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (state.isBreathPause) BrassGold.copy(alpha = 0.5f) else EmeraldConfirm.copy(alpha = 0.5f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (state.isBreathPause) Icons.Rounded.Air else Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = if (state.isBreathPause) BrassGoldBright else EmeraldConfirm,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = when {
                            state.isBreathPause -> "Nefes / Susma filtreleniyor"
                            state.isVoicedNow -> "Ses alınıyor · Notlar biriktiriliyor"
                            else -> "Ses bekleniyor…"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (state.isBreathPause) BrassGoldBright else EmeraldConfirm,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Calm central pulsing ring & timer
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(172.dp)
                        .scale(if (state.isVoicedNow) pulse else 1f)
                        .clip(CircleShape)
                        .background(
                            if (state.isVoicedNow) BrassGoldContainer.copy(alpha = 0.55f)
                            else ObsidianSurfaceHigh.copy(alpha = 0.55f)
                        )
                )
                Box(
                    modifier = Modifier
                        .size(138.dp)
                        .clip(CircleShape)
                        .background(ObsidianSurface)
                        .border(
                            2.dp,
                            if (state.isVoicedNow) BrassGold else ObsidianOutlineSubtle,
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = formatDurationMmSs(state.elapsedMs),
                            style = MaterialTheme.typography.displaySmall,
                            color = ParchmentText,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Net: ${formatDurationMmSs(state.voicedMs)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (canAnalyzeNow) IznikTurquoise else MutedStoneText
                        )
                    }
                }
            }

            // Soft RMS level bar
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LinearProgressIndicator(
                    progress = { level },
                    color = if (state.isBreathPause) DimSlateText else BrassGold,
                    trackColor = ObsidianSurfaceHigh,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .height(8.dp)
                        .clip(RoundedCornerShape(99.dp))
                )
                Text(
                    text = state.currentPerdeName?.let { "Anlık perde: $it" }
                        ?: "Tahmin gizli tutulur · Durdurunca iki sonuç birlikte açılır",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedStoneText,
                    textAlign = TextAlign.Center
                )
            }

            // Live counters row (Cümle / Nefes / Kararlı Nota)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BatchStatTile("Cümle", state.phraseCount.toString(), IznikTurquoise, Modifier.weight(1f))
                BatchStatTile("Nefes", state.breathCount.toString(), BrassGoldBright, Modifier.weight(1f))
                BatchStatTile("Nota", state.stableNoteCount.toString(), EmeraldConfirm, Modifier.weight(1f))
            }
        }

        // Actions
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!canAnalyzeNow) {
                Text(
                    text = "Analiz için en az 2 saniyelik net okuma bekleniyor (önerilen: 10+ sn)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedStoneText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Button(
                onClick = onStopAndAnalyze,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AnatolianRose,
                    contentColor = Color(0xFF1B090C)
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .testTag("batch_stop_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Stop,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.batch_stop_and_analyze),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            OutlinedButton(
                onClick = onCancel,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("batch_cancel_button")
            ) {
                Text(stringResource(R.string.action_cancel), color = MutedStoneText)
            }
        }
    }
}

@Composable
private fun BatchAnalyzingContent() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(24.dp)
        ) {
            CircularProgressIndicator(
                color = BrassGold,
                trackColor = ObsidianSurfaceHigh,
                modifier = Modifier.size(52.dp)
            )
            Text(
                text = "Kayıt bütüncül analiz ediliyor…",
                style = MaterialTheme.typography.titleMedium,
                color = ParchmentText,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Nefes araları ayıklanıyor, notalar birleştiriliyor ve dinamik tahminle karşılaştırılıyor.",
                style = MaterialTheme.typography.bodySmall,
                color = MutedStoneText,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun BatchResultContent(
    report: BatchAnalysisReport,
    isSaved: Boolean,
    savedMakamName: String?,
    onConfirmCandidate: (MakamCandidate) -> Unit,
    onPickOtherMakam: () -> Unit,
    onNewRecording: () -> Unit,
    onBackToIdle: () -> Unit
) {
    val batchWinner = report.batchTop.firstOrNull()
    val dynamicWinner = report.dynamicTop.firstOrNull()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header + new take action
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.batch_result_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = ParchmentText,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Toplu ${formatDurationMmSs(report.totalDurationMs)} · Net ${formatDurationMmSs(report.voicedDurationMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedStoneText
                    )
                }
                OutlinedButton(
                    onClick = onNewRecording,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("batch_new_recording_btn")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp), tint = BrassGoldBright)
                    Spacer(Modifier.width(6.dp))
                    Text("Yeni", color = BrassGoldBright)
                }
            }
        }

        // Short recording info banner
        if (report.isShortRecording) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = BrassGoldContainer,
                    border = androidx.compose.foundation.BorderStroke(1.dp, BrassGold.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = BrassGoldBright, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Kısa kayıt · Daha sağlam sonuç için 10+ sn net okuma önerilir.",
                            style = MaterialTheme.typography.bodySmall,
                            color = BrassGoldBright
                        )
                    }
                }
            }
        }

        // Agreement banner
        item {
            val badgeBg = if (report.isAgreement) EmeraldContainer else BrassGoldContainer
            val badgeFg = if (report.isAgreement) EmeraldConfirm else BrassGoldBright
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = badgeBg,
                border = androidx.compose.foundation.BorderStroke(1.dp, badgeFg.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (report.isAgreement) Icons.Rounded.CheckCircle else Icons.AutoMirrored.Rounded.CompareArrows,
                        contentDescription = null,
                        tint = badgeFg,
                        modifier = Modifier.size(24.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (report.isAgreement) "İki Yöntem Uyumlu" else "Farklı Tahmin · Karşılaştır",
                            style = MaterialTheme.typography.titleSmall,
                            color = badgeFg,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = report.agreementSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = ParchmentText.copy(alpha = 0.9f)
                        )
                    }
                }
            }
        }

        // Side-by-side comparison cards
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ComparisonCard(
                    title = "Toplu Analiz",
                    badge = "Bütüncül",
                    accentColor = BrassGold,
                    accentContainer = BrassGoldContainer,
                    candidates = report.batchTop,
                    modifier = Modifier.weight(1f)
                )
                ComparisonCard(
                    title = "Dinamik Tahmin",
                    badge = "Canlı",
                    accentColor = IznikTurquoise,
                    accentContainer = IznikContainer,
                    candidates = report.dynamicTop,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Breath & phrase metrics strip
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BatchStatTile("Cümle", "${report.phraseCount}", IznikTurquoise, Modifier.weight(1f))
                BatchStatTile("Nefes", "${report.breathCount}", BrassGoldBright, Modifier.weight(1f))
                BatchStatTile("Kararlılık", "%${report.stabilityPercent}", EmeraldConfirm, Modifier.weight(1f))
            }
        }

        // Seyir, Entry Register & Cadence card
        item {
            val seyirLabel = when (report.seyirDetected) {
                "inici" -> "İnici"
                "cikici" -> "Çıkıcı"
                else -> "Çıkıcı-İnici"
            }
            val seyirIcon = when (report.seyirDetected) {
                "inici" -> Icons.AutoMirrored.Rounded.TrendingDown
                "cikici" -> Icons.AutoMirrored.Rounded.TrendingUp
                else -> Icons.AutoMirrored.Rounded.TrendingFlat
            }
            val entryLabel = when (report.entryRegister) {
                "tiz" -> "Tîzden Giriş"
                "karar" -> "Karardan Giriş"
                else -> "Orta Bölge"
            }
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianOutlineSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Seyir ve Durak Özeti",
                        style = MaterialTheme.typography.titleSmall,
                        color = BrassGoldBright,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SummaryPill(icon = seyirIcon, label = "Seyir", value = seyirLabel, tint = IznikTurquoise, modifier = Modifier.weight(1f))
                        SummaryPill(icon = Icons.Rounded.GraphicEq, label = "Giriş", value = entryLabel, tint = BrassGoldBright, modifier = Modifier.weight(1f))
                        SummaryPill(icon = Icons.Rounded.MusicNote, label = "Durak", value = report.cadencePerdeName, tint = EmeraldConfirm, modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        // Note distribution card
        if (report.noteStats.isNotEmpty()) {
            item {
                val maxShare = report.noteStats.maxOf { it.sharePercent }.coerceAtLeast(1)
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ObsidianSurface,
                    border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianOutlineSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Basılan Notalar (Süre Dağılımı)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = ParchmentText,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (report.filteredOrnamentMs >= 100L) {
                                    Text(
                                        text = "Elenen nağme: ${String.format(Locale.US, "%.1f sn", report.filteredOrnamentMs / 1000.0)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = IznikTurquoise
                                    )
                                }
                            }
                            if (report.sustainModeLabel.isNotBlank()) {
                                Text(
                                    text = "${report.sustainModeLabel} · ${report.sustainModeSummary}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DimSlateText
                                )
                            }
                        }
                        report.noteStats.forEachIndexed { idx, stat ->
                            NoteBarRow(stat = stat, maxShare = maxShare, isPrimary = idx == 0)
                        }
                    }
                }
            }
        }

        // One-tap confirmation & personal learning section
        item {
            AnimatedVisibility(
                visible = true,
                enter = fadeIn(spring())
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (isSaved) EmeraldContainer else ObsidianSurfaceHigh,
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        if (isSaved) EmeraldConfirm.copy(alpha = 0.55f) else BrassGold.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (isSaved) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = EmeraldConfirm)
                                Column {
                                    Text(
                                        text = "Kişisel öğrenmeye eklendi",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = EmeraldConfirm,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${savedMakamName ?: "Makam"} şablonun bu kayıtla güncellendi ve geçmişe kaydedildi.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ParchmentText.copy(alpha = 0.9f)
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "Hangisi doğruydu? Öğrenmeye ekle",
                                style = MaterialTheme.typography.titleSmall,
                                color = BrassGoldBright,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Seçiminiz karar perdesine göre hizalanıp kişisel makam şablonunuza kaydedilir.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MutedStoneText
                            )
                            if (batchWinner != null) {
                                Button(
                                    onClick = { onConfirmCandidate(batchWinner) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BrassGold,
                                        contentColor = OnBrassGold
                                    ),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("batch_confirm_batch_btn")
                                ) {
                                    Text(
                                        text = "Toplu Doğru: ${batchWinner.makam.ad}",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            if (dynamicWinner != null && !report.isAgreement) {
                                OutlinedButton(
                                    onClick = { onConfirmCandidate(dynamicWinner) },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("batch_confirm_dynamic_btn")
                                ) {
                                    Text(
                                        text = "Dinamik Doğru: ${dynamicWinner.makam.ad}",
                                        color = IznikTurquoise,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = onPickOtherMakam,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("batch_pick_other_btn")
                            ) {
                                Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp), tint = ParchmentText)
                                Spacer(Modifier.width(6.dp))
                                Text("Başka Makam Seç", color = ParchmentText)
                            }
                        }
                    }
                }
            }
        }

        item {
            TextButton(
                onClick = onBackToIdle,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text("Hazır Ekranına Dön", color = MutedStoneText)
            }
        }
    }
}

@Composable
private fun ComparisonCard(
    title: String,
    badge: String,
    accentColor: Color,
    accentContainer: Color,
    candidates: List<MakamCandidate>,
    modifier: Modifier = Modifier
) {
    val winner = candidates.firstOrNull()
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = ObsidianSurface,
        border = androidx.compose.foundation.BorderStroke(1.dp, accentColor.copy(alpha = 0.42f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = accentColor,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = accentContainer
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = accentColor,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }

            if (winner != null) {
                Text(
                    text = winner.makam.ad,
                    style = MaterialTheme.typography.titleMedium,
                    color = ParchmentText,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Karar: ${winner.tonicName} · %${winner.confidencePercent}",
                    style = MaterialTheme.typography.labelSmall,
                    color = accentColor
                )
                HorizontalDivider(color = ObsidianOutlineSubtle, thickness = 1.dp)
                candidates.drop(1).forEachIndexed { idx, c ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${idx + 2}. ${c.makam.ad}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedStoneText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "%${c.confidencePercent}",
                            style = MaterialTheme.typography.labelSmall,
                            color = DimSlateText
                        )
                    }
                }
            } else {
                Text(
                    text = "Veri yok",
                    style = MaterialTheme.typography.bodySmall,
                    color = DimSlateText
                )
            }
        }
    }
}

@Composable
private fun NoteBarRow(stat: BatchNoteStat, maxShare: Int, isPrimary: Boolean) {
    val barFraction = (stat.sharePercent.toFloat() / maxShare.toFloat()).coerceIn(0.06f, 1f)
    val secStr = String.format(Locale.US, "%.1f sn", stat.totalDurationMs / 1000.0)
    val labelColor = when {
        isPrimary -> BrassGoldBright
        stat.isAnchor -> ParchmentText
        else -> DimSlateText
    }
    val barColor = when {
        isPrimary -> BrassGold
        stat.isAnchor -> IznikTurquoise
        else -> DimSlateText.copy(alpha = 0.45f)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = stat.perdeName,
                    style = MaterialTheme.typography.bodySmall,
                    color = labelColor,
                    fontWeight = if (isPrimary) FontWeight.Bold else if (stat.isAnchor) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (stat.isAnchor) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isPrimary) BrassGoldContainer else IznikContainer
                    ) {
                        Text(
                            text = "Ana",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isPrimary) BrassGoldBright else IznikTurquoise,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                Text(
                    text = "· ${stat.occurrenceCount}x",
                    style = MaterialTheme.typography.labelSmall,
                    color = DimSlateText
                )
            }
            Text(
                text = "$secStr  %${stat.sharePercent}",
                style = MaterialTheme.typography.labelSmall,
                color = if (isPrimary) BrassGoldBright else if (stat.isAnchor) MutedStoneText else DimSlateText
            )
        }
        LinearProgressIndicator(
            progress = { barFraction },
            color = barColor,
            trackColor = ObsidianSurfaceHigh,
            strokeCap = StrokeCap.Round,
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(99.dp))
        )
    }
}

@Composable
private fun BatchStatTile(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianSurface,
        border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianOutlineSubtle),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = accent,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MutedStoneText
            )
        }
    }
}

@Composable
private fun SummaryPill(
    icon: ImageVector,
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianSurfaceHigh,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = DimSlateText
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = ParchmentText,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun BatchInfoChip(
    icon: ImageVector,
    label: String,
    tint: Color,
    container: Color
) {
    Surface(
        shape = RoundedCornerShape(99.dp),
        color = container
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = tint,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun HowItWorksRow(icon: ImageVector, title: String, desc: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(ObsidianSurfaceHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = IznikTurquoise, modifier = Modifier.size(18.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = ParchmentText,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = MutedStoneText
            )
        }
    }
}

@Composable
private fun BatchMakamPickerDialog(
    makams: List<Makam>,
    onDismiss: () -> Unit,
    onSelect: (Makam) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(makams, query) {
        val q = query.trim().lowercase(Locale.forLanguageTag("tr"))
        if (q.isEmpty()) makams
        else makams.filter { it.ad.lowercase(Locale.forLanguageTag("tr")).contains(q) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurfaceHigh,
        title = { Text("Doğru Makamı Seçin", color = ParchmentText) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Makam ara…") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(filtered, key = { it.id }) { m ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ObsidianSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { onSelect(m) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = m.ad,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ParchmentText,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = when (m.seyir) {
                                        "inici" -> "İnici"
                                        "cikici" -> "Çıkıcı"
                                        else -> "Çıkıcı-İnici"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MutedStoneText
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), color = MutedStoneText)
            }
        }
    )
}
