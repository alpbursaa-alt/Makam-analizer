package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.FilePlayerState
import com.example.data.AnalysisProfile
import com.example.data.FeedEntry
import com.example.data.Makam
import com.example.data.ModulationPhase
import com.example.data.PersonalTemplate
import com.example.data.SustainFilterMode
import com.example.data.formatDurationMmSs
import com.example.ui.AnalysisMode
import com.example.ui.LiveUiState
import com.example.ui.components.PitchTimelineCanvas
import com.example.ui.components.TunerGauge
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

@Composable
fun ListenScreen(
    state: LiveUiState,
    filePlayerState: FilePlayerState,
    makams: List<Makam>,
    personalTemplates: Map<String, PersonalTemplate>,
    hasMicPermission: Boolean,
    engineLabel: String,
    activeInstrumentLabel: String,
    analysisProfile: AnalysisProfile,
    onSelectAnalysisProfile: (AnalysisProfile) -> Unit,
    sustainMode: SustainFilterMode,
    onSelectSustainMode: (SustainFilterMode) -> Unit,
    onToggleMic: () -> Unit,
    onPickFile: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onToggleDrone: (Makam?) -> Unit,
    onPlaySampleSeyir: (Makam) -> Unit,
    onToggleFilePlay: () -> Unit,
    onSeekFile: (Long) -> Unit,
    onCloseFilePlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isListening = state.mode == AnalysisMode.LIVE_MIC
    val isAnalyzingFile = state.mode == AnalysisMode.FILE_ANALYSIS
    val isActive = isListening || isAnalyzingFile
    val activeMakam = state.modulation.activeMakam
    val activeTemplate = activeMakam?.let { personalTemplates[it.id] }
    val demoMakam = activeMakam ?: makams.find { it.id == "rast" } ?: makams.firstOrNull()
    val playbackFrac = if (filePlayerState.uri != null && filePlayerState.durationMs > 0L) {
        (filePlayerState.positionMs.toFloat() / filePlayerState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else null

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Minimal header strip
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(isActive = isActive, isFile = isAnalyzingFile)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when {
                                isListening -> "${stringResource(R.string.status_listening)} · ${formatDurationMmSs(state.elapsedMs)}"
                                isAnalyzingFile -> "${state.fileName ?: "Dosya"} · %${(state.fileProgress * 100).toInt()}"
                                else -> stringResource(R.string.status_idle)
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isActive) MaterialTheme.colorScheme.onSurface else MutedStoneText
                        )
                    }
                    Surface(
                        color = ObsidianSurfaceHigh,
                        shape = RoundedCornerShape(99.dp)
                    ) {
                        Text(
                            text = engineLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = IznikTurquoise,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // 1A. Compact 3-mode analysis profile selector (Hızlı / Dengeli / Oturaklı)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AnalysisProfile.entries.forEach { profile ->
                        val selected = analysisProfile == profile
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectAnalysisProfile(profile) },
                            label = {
                                Text(
                                    text = profile.label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = BrassGoldContainer,
                                selectedLabelColor = BrassGold
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("profile_chip_${profile.name.lowercase()}")
                        )
                    }
                }
            }

            // 1A-2. Compact 3-level Asma Kalış (Sustain Filter) chip row in Iznik Turquoise
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                                    .testTag("sustain_chip_${mode.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            // 1B. Ambient noise / clipping warning
            if (state.isNoisyEnvironment && isListening) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AnatolianRoseContainer, RoundedCornerShape(14.dp))
                            .border(1.dp, AnatolianRose.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AnatolianRose, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Ortam gürültülü veya ses çok yüksek. Daha net analiz için mikrofonu biraz uzaklaştırın.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // 2. File analysis progress bar
            if (isAnalyzingFile) {
                item {
                    LinearProgressIndicator(
                        progress = { state.fileProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(99.dp)),
                        color = IznikTurquoise,
                        trackColor = ObsidianSurfaceHigh
                    )
                }
            }

            // 2B. Synchronized audio file mini-player
            if (filePlayerState.uri != null && !isListening) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianSurface, RoundedCornerShape(16.dp))
                            .border(1.dp, IznikTurquoise.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = onToggleFilePlay) {
                                Icon(
                                    imageVector = if (filePlayerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = "Oynat veya duraklat",
                                    tint = IznikTurquoise
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = filePlayerState.displayName ?: "Ses dosyası",
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${formatDurationMmSs(filePlayerState.positionMs)} / ${formatDurationMmSs(filePlayerState.durationMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MutedStoneText
                                )
                            }
                            IconButton(onClick = onCloseFilePlayer) {
                                Icon(Icons.Rounded.Close, contentDescription = "Oynatıcıyı kapat", tint = DimSlateText)
                            }
                        }
                        if (filePlayerState.durationMs > 0L) {
                            Slider(
                                value = filePlayerState.positionMs.toFloat(),
                                onValueChange = { onSeekFile(it.toLong()) },
                                valueRange = 0f..filePlayerState.durationMs.toFloat(),
                                colors = SliderDefaults.colors(thumbColor = IznikTurquoise, activeTrackColor = IznikTurquoise)
                            )
                        }
                    }
                }
            }

            // 3. Hero Makam Card with smooth fade transition + modulation state
            item {
                val cardBrush = Brush.verticalGradient(
                    listOf(
                        when (state.modulation.phase) {
                            ModulationPhase.GECKI_ONAYLANDI -> Color(0xFF2B1C24)
                            ModulationPhase.DONUS -> Color(0xFF142720)
                            ModulationPhase.GECKI_ADAYI -> Color(0xFF241E14)
                            ModulationPhase.ANA_MAKAM -> Color(0xFF1B1914)
                        },
                        ObsidianSurface
                    )
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(cardBrush, RoundedCornerShape(24.dp))
                        .border(
                            width = 1.dp,
                            color = when (state.modulation.phase) {
                                ModulationPhase.GECKI_ONAYLANDI -> AnatolianRose.copy(alpha = 0.6f)
                                ModulationPhase.DONUS -> EmeraldConfirm.copy(alpha = 0.6f)
                                ModulationPhase.GECKI_ADAYI -> BrassGold.copy(alpha = 0.4f)
                                ModulationPhase.ANA_MAKAM -> ObsidianOutlineSubtle
                            },
                            shape = RoundedCornerShape(24.dp)
                        )
                        .padding(18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ModulationPhaseBadge(phase = state.modulation.phase)
                        if (activeTemplate?.isWellKnown == true) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .background(EmeraldContainer, RoundedCornerShape(99.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Verified,
                                    contentDescription = null,
                                    tint = EmeraldConfirm,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "İyi tanınıyor",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldConfirm
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    val isWarmingUp = isActive && activeMakam == null && state.modulation.isWarmingUp
                    val animatedHeroPct by animateIntAsState(
                        targetValue = state.modulation.activeConfidence,
                        animationSpec = tween(durationMillis = 280),
                        label = "hero_conf"
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        AnimatedContent(
                            targetState = activeMakam?.ad ?: if (isWarmingUp) "Dinleniyor…" else if (isActive) "Analiz ediliyor…" else "Makam",
                            transitionSpec = { fadeIn(tween(380)) togetherWith fadeOut(tween(240)) },
                            label = "makam_title",
                            modifier = Modifier.weight(1f)
                        ) { title ->
                            Text(
                                text = title,
                                style = MaterialTheme.typography.displayLarge,
                                color = if (activeMakam != null) MaterialTheme.colorScheme.onSurface else MutedStoneText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (activeMakam != null) {
                            Text(
                                text = "%$animatedHeroPct",
                                style = MaterialTheme.typography.headlineLarge.copy(
                                    fontFamily = MaterialTheme.typography.labelMedium.fontFamily,
                                    color = BrassGold
                                ),
                                modifier = Modifier.padding(start = 8.dp, bottom = 4.dp)
                            )
                        } else if (isWarmingUp) {
                            Text(
                                text = "%${(state.modulation.warmupProgress * 100).toInt()}",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = MaterialTheme.typography.labelMedium.fontFamily,
                                    color = IznikTurquoise
                                ),
                                modifier = Modifier.padding(start = 8.dp, bottom = 6.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = when {
                            activeMakam != null -> "${activeMakam.ad}, karar ${state.modulation.activeTonicName} · ${seyirLabel(activeMakam.seyir)}"
                            isWarmingUp -> "İlk makam kilitlemesi için kararlı ses biriktiriliyor (${analysisProfile.label} mod)…"
                            else -> "Mikrofonu başlatın veya yerel ses dosyası seçin. Tüm analiz cihazınızda kalır."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedStoneText
                    )

                    if (isWarmingUp) {
                        Spacer(modifier = Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { state.modulation.warmupProgress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(99.dp)),
                            color = IznikTurquoise,
                            trackColor = ObsidianSurfaceHigh
                        )
                    }

                    // Modulation banner & hysteresis progress bar
                    AnimatedVisibility(visible = state.modulation.bannerMessage != null) {
                        Column(modifier = Modifier.padding(top = 12.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        color = when (state.modulation.phase) {
                                            ModulationPhase.DONUS -> EmeraldContainer
                                            ModulationPhase.GECKI_ONAYLANDI -> AnatolianRoseContainer
                                            else -> BrassGoldContainer
                                        },
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SwapHoriz,
                                    contentDescription = null,
                                    tint = when (state.modulation.phase) {
                                        ModulationPhase.DONUS -> EmeraldConfirm
                                        ModulationPhase.GECKI_ONAYLANDI -> AnatolianRose
                                        else -> BrassGold
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = state.modulation.bannerMessage ?: "",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            if (state.modulation.phase == ModulationPhase.GECKI_ADAYI) {
                                Spacer(modifier = Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { state.modulation.candidateProgress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(99.dp)),
                                    color = BrassGold,
                                    trackColor = ObsidianSurfaceHigh
                                )
                            }
                        }
                    }

                    // Top-3 Candidates row
                    if (state.topCandidates.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            state.topCandidates.forEachIndexed { idx, cand ->
                                val isWinner = idx == 0
                                val smoothPct by animateIntAsState(
                                    targetValue = cand.confidencePercent,
                                    animationSpec = tween(durationMillis = 260),
                                    label = "cand_pct_${cand.makam.id}"
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .background(
                                            if (isWinner) BrassGoldContainer else ObsidianSurfaceHigh,
                                            RoundedCornerShape(12.dp)
                                        )
                                        .border(
                                            1.dp,
                                            if (isWinner) BrassGold.copy(alpha = 0.45f) else Color.Transparent,
                                            RoundedCornerShape(12.dp)
                                        )
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = cand.makam.ad,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (isWinner) BrassGold else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "%$smoothPct · ${cand.tonicName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MutedStoneText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3B. Dem (Drone) & Sample Seyir practice bar
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = state.isDroneActive,
                        onClick = { onToggleDrone(demoMakam) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (state.isDroneActive) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(
                                text = if (state.isDroneActive) "Dem: ${state.droneMakamName ?: ""}" else "Karar Dem Sesi",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = BrassGoldContainer,
                            selectedLabelColor = BrassGold,
                            selectedLeadingIconColor = BrassGold
                        ),
                        modifier = Modifier.weight(1f).testTag("drone_toggle_chip")
                    )

                    if (demoMakam != null) {
                        FilterChip(
                            selected = state.isPlayingSeyir,
                            onClick = { onPlaySampleSeyir(demoMakam) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (state.isPlayingSeyir) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = if (state.isPlayingSeyir) "Durdur" else "${demoMakam.ad} · $activeInstrumentLabel",
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = IznikContainer,
                                selectedLabelColor = IznikTurquoise,
                                selectedLeadingIconColor = IznikTurquoise
                            ),
                            modifier = Modifier.weight(1f).testTag("sample_seyir_chip")
                        )
                    }
                }
            }

            // 4. Precision Koma Tuner Gauge
            item {
                TunerGauge(
                    reading = state.currentReading,
                    isVoiced = state.isVoicedNow,
                    confidence = state.currentConfidence
                )
            }

            // 4B. Live sustain lock HUD pill while listening / analyzing
            if (isActive) {
                item {
                    val locked = state.isSustainLocked
                    val dwell = state.isVoicedNow && !locked
                    val bgColor = when {
                        locked -> EmeraldContainer
                        dwell -> BrassGoldContainer
                        else -> ObsidianSurface
                    }
                    val accent = when {
                        locked -> EmeraldConfirm
                        dwell -> BrassGoldBright
                        else -> DimSlateText
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = bgColor,
                        border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sustain_lock_hud")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (locked) Icons.Rounded.Lock else Icons.Rounded.Schedule,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = when {
                                            locked -> "Ana perde kilitlendi"
                                            dwell -> "Duruş bekleniyor…"
                                            else -> "Kararlı ses bekleniyor"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = accent,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(
                                    text = "${sustainMode.label} · ${sustainMode.minHoldMs} ms+",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MutedStoneText
                                )
                            }
                            if (dwell) {
                                LinearProgressIndicator(
                                    progress = { state.pendingHoldProgress.coerceIn(0f, 1f) },
                                    color = BrassGoldBright,
                                    trackColor = ObsidianSurfaceHigh,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(99.dp))
                                )
                            }
                        }
                    }
                }
            }

            // 5. Scrolling Piano-Roll Timeline with active makam guide lines & playback cursor
            item {
                PitchTimelineCanvas(
                    points = state.timeline,
                    activeMakam = activeMakam,
                    activeTonicKoma = state.modulation.activeTonicKoma,
                    playbackCursorFraction = playbackFrac,
                    heightDp = 188
                )
            }

            // 6. Live Event Stream ("Şu an: Uşşak seyri", "Geçki: Uşşak → Hüseynî (00:42)")
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = BrassGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Canlı Akış",
                        style = MaterialTheme.typography.labelLarge,
                        color = MutedStoneText
                    )
                }
            }

            if (state.feed.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianSurface, RoundedCornerShape(14.dp))
                            .border(1.dp, ObsidianOutlineSubtle, RoundedCornerShape(14.dp))
                            .padding(14.dp)
                    ) {
                        Text(
                            text = if (isActive) "Seyir ve geçki olayları tespit edildiğinde burada listelenir…" else "Henüz canlı akış kaydı yok.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DimSlateText
                        )
                    }
                }
            } else {
                items(state.feed.take(6), key = { it.id }) { entry ->
                    FeedRow(entry = entry)
                }
            }
        }

        // One-handed thumb action dock at bottom
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            shape = RoundedCornerShape(24.dp),
            color = ObsidianSurfaceHigh.copy(alpha = 0.96f),
            tonalElevation = 8.dp,
            shadowElevation = 12.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianOutlineSubtle)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        if (!hasMicPermission && !isActive) {
                            onRequestMicPermission()
                        } else {
                            onToggleMic()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .testTag("mic_toggle_button"),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isActive) AnatolianRose else BrassGold,
                        contentColor = if (isActive) Color.White else OnBrassGold
                    )
                ) {
                    Icon(
                        imageVector = if (isActive) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = stringResource(R.string.cd_mic_button),
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isActive) stringResource(R.string.action_stop) else stringResource(R.string.action_start_mic),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }

                OutlinedButton(
                    onClick = onPickFile,
                    enabled = !isAnalyzingFile,
                    modifier = Modifier
                        .height(54.dp)
                        .testTag("pick_file_button"),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = IznikTurquoise),
                    border = androidx.compose.foundation.BorderStroke(1.dp, IznikTurquoise.copy(alpha = 0.5f)),
                    contentPadding = PaddingValues(horizontal = 16.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AudioFile,
                        contentDescription = stringResource(R.string.cd_file_button),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Dosya",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusDot(isActive: Boolean, isFile: Boolean) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val pulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = if (isActive) 1.45f else 1f,
        animationSpec = infiniteRepeatable(tween(750), RepeatMode.Reverse),
        label = "pulse_scale"
    )
    val dotColor = when {
        isFile -> IznikTurquoise
        isActive -> AnatolianRose
        else -> DimSlateText
    }
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(14.dp)) {
        if (isActive) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .scale(pulse)
                    .background(dotColor.copy(alpha = 0.3f), CircleShape)
            )
        }
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(dotColor, CircleShape)
        )
    }
}

@Composable
private fun ModulationPhaseBadge(phase: ModulationPhase) {
    val (bg, fg) = when (phase) {
        ModulationPhase.ANA_MAKAM -> IznikContainer to IznikTurquoise
        ModulationPhase.GECKI_ADAYI -> BrassGoldContainer to BrassGold.copy(alpha = 0.8f)
        ModulationPhase.GECKI_ONAYLANDI -> AnatolianRoseContainer to AnatolianRose
        ModulationPhase.DONUS -> EmeraldContainer to EmeraldConfirm
    }
    Box(
        modifier = Modifier
            .background(bg, RoundedCornerShape(99.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = phase.label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = fg
        )
    }
}

@Composable
private fun FeedRow(entry: FeedEntry) {
    val accent = when (entry.kind) {
        FeedEntry.Kind.MODULATION -> AnatolianRose
        FeedEntry.Kind.RETURN -> EmeraldConfirm
        FeedEntry.Kind.CANDIDATE -> BrassGold
        else -> IznikTurquoise
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ObsidianSurface, RoundedCornerShape(14.dp))
            .border(1.dp, ObsidianOutlineSubtle, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(accent, CircleShape)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = entry.text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = entry.formattedTime,
            style = MaterialTheme.typography.labelSmall,
            color = DimSlateText
        )
    }
}

private fun seyirLabel(seyir: String): String = when (seyir) {
    "cikici" -> "Çıkıcı seyir"
    "inici" -> "İnici seyir"
    else -> "Çıkıcı-inici seyir"
}
