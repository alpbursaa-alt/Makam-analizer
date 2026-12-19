package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.InstrumentType
import com.example.data.PlaybackUiState
import com.example.data.SynthSettings
import com.example.ui.theme.AnatolianRose
import com.example.ui.theme.AnatolianRoseContainer
import com.example.ui.theme.BrassGold
import com.example.ui.theme.BrassGoldContainer
import com.example.ui.theme.DimSlateText
import com.example.ui.theme.IznikTurquoise
import com.example.ui.theme.MutedStoneText
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianOutlineSubtle
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import kotlin.math.roundToInt

/**
 * Studio instrument rack & expandable expression/effect panel for the Makamlar screen.
 */
@Composable
fun InstrumentStudioPanel(
    synthSettings: SynthSettings,
    playbackState: PlaybackUiState,
    onSelectInstrument: (InstrumentType) -> Unit,
    onUpdateSynth: ((SynthSettings) -> SynthSettings) -> Unit,
    onStopSeyir: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(ObsidianSurface, RoundedCornerShape(20.dp))
            .border(1.dp, ObsidianOutlineSubtle, RoundedCornerShape(20.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Enstrüman Stüdyosu",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "44.1 kHz · ${synthSettings.instrument.label} · ${synthSettings.tempoBpm} BPM",
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedStoneText
                )
            }
            Surface(
                shape = RoundedCornerShape(99.dp),
                color = if (expanded) BrassGoldContainer else ObsidianSurfaceHigh,
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .clickable { expanded = !expanded }
                    .testTag("toggle_studio_effects_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "İfade ve efekt kontrolleri",
                        tint = if (expanded) BrassGold else MutedStoneText,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Efektler",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (expanded) BrassGold else MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = if (expanded) BrassGold else MutedStoneText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // Horizontal 6-instrument cards
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 2.dp)
        ) {
            items(InstrumentType.entries) { inst ->
                val selected = synthSettings.instrument == inst
                Column(
                    modifier = Modifier
                        .width(132.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (selected) BrassGoldContainer else ObsidianSurfaceHigh)
                        .border(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) BrassGold else ObsidianOutlineSubtle,
                            shape = RoundedCornerShape(16.dp)
                        )
                        .clickable { onSelectInstrument(inst) }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("studio_inst_${inst.name.lowercase()}"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .background(
                                if (selected) BrassGold.copy(alpha = 0.22f) else ObsidianBg,
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = instrumentIcon(inst),
                            contentDescription = inst.label,
                            tint = if (selected) BrassGold else IznikTurquoise,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    Text(
                        text = inst.label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold
                        ),
                        color = if (selected) BrassGold else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = inst.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f) else DimSlateText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Expandable expression & reverb controls
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ObsidianBg, RoundedCornerShape(14.dp))
                    .border(1.dp, ObsidianOutlineSubtle, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudioSlider(
                    label = "Tempo",
                    valueText = "${synthSettings.tempoBpm} BPM",
                    value = synthSettings.tempoBpm.toFloat(),
                    range = 60f..150f,
                    enabled = true,
                    accent = BrassGold,
                    testTag = "slider_tempo_bpm",
                    onValueChange = { v ->
                        onUpdateSynth { it.copy(tempoBpm = v.roundToInt().coerceIn(60, 150)) }
                    }
                )
                StudioSlider(
                    label = "Salon Yankısı",
                    valueText = "%${(synthSettings.reverbAmount * 100).roundToInt()}",
                    value = synthSettings.reverbAmount,
                    range = 0f..0.85f,
                    enabled = true,
                    accent = IznikTurquoise,
                    testTag = "slider_reverb",
                    onValueChange = { v ->
                        onUpdateSynth { it.copy(reverbAmount = v.coerceIn(0f, 0.85f)) }
                    }
                )
                val vibratoApplicable = synthSettings.instrument != InstrumentType.PIYANO &&
                    synthSettings.instrument != InstrumentType.KANUN
                StudioSlider(
                    label = if (vibratoApplicable) "Vibrato" else "Vibrato (Sabit akort)",
                    valueText = "%${(synthSettings.vibratoDepth * 100).roundToInt()}",
                    value = synthSettings.vibratoDepth,
                    range = 0f..1f,
                    enabled = vibratoApplicable,
                    accent = BrassGold,
                    testTag = "slider_vibrato",
                    onValueChange = { v ->
                        onUpdateSynth { it.copy(vibratoDepth = v.coerceIn(0f, 1f)) }
                    }
                )
                val glissApplicable = synthSettings.instrument.supportsGlissando
                StudioSlider(
                    label = if (glissApplicable) "Glissando" else "Glissando (Sadece kaydırmalı çalgı)",
                    valueText = "${synthSettings.glissandoMs} ms",
                    value = synthSettings.glissandoMs.toFloat(),
                    range = 0f..240f,
                    enabled = glissApplicable,
                    accent = AnatolianRose,
                    testTag = "slider_glissando",
                    onValueChange = { v ->
                        onUpdateSynth { it.copy(glissandoMs = v.roundToInt().coerceIn(0, 240)) }
                    }
                )
            }
        }

        // Live "Şu an çalıyor" bar
        AnimatedVisibility(visible = playbackState.isPlayingSeyir) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AnatolianRoseContainer, RoundedCornerShape(14.dp))
                    .border(1.dp, AnatolianRose.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = AnatolianRose,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Şu an çalıyor: ${playbackState.playingMakamName ?: ""}",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val perdeInfo = playbackState.activePerdeName?.let { name ->
                            val k = playbackState.activeKoma?.let { " (+${it}k)" } ?: ""
                            "$name$k · ${synthSettings.instrument.label}"
                        } ?: synthSettings.instrument.label
                        Text(
                            text = perdeInfo,
                            style = MaterialTheme.typography.labelSmall,
                            color = BrassGold
                        )
                    }
                    IconButton(
                        onClick = onStopSeyir,
                        modifier = Modifier.testTag("studio_stop_seyir_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = "Seyiri durdur",
                            tint = AnatolianRose
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { playbackState.progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(99.dp)),
                    color = BrassGold,
                    trackColor = ObsidianBg
                )
            }
        }
    }
}

@Composable
private fun StudioSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    accent: androidx.compose.ui.graphics.Color,
    testTag: String,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else DimSlateText
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (enabled) accent else DimSlateText
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = ObsidianSurfaceHigh
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .testTag(testTag)
        )
    }
}
