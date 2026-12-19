package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Piano
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.audio.SeyirComposer
import com.example.data.InstrumentType
import com.example.data.Makam
import com.example.data.PlaybackUiState
import com.example.data.SynthSettings
import com.example.dsp.KomaSystem
import com.example.ui.theme.AnatolianRose
import com.example.ui.theme.AnatolianRoseContainer
import com.example.ui.theme.BrassGold
import com.example.ui.theme.BrassGoldContainer
import com.example.ui.theme.DimSlateText
import com.example.ui.theme.IznikContainer
import com.example.ui.theme.IznikTurquoise
import com.example.ui.theme.MutedStoneText
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianOutlineSubtle
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.OnBrassGold
import java.util.Locale

fun instrumentIcon(type: InstrumentType): ImageVector = when (type) {
    InstrumentType.ARABESK_KEMAN -> Icons.Rounded.GraphicEq
    InstrumentType.PIYANO -> Icons.Rounded.Piano
    InstrumentType.UD -> Icons.Rounded.MusicNote
    InstrumentType.NEY -> Icons.Rounded.GraphicEq
    InstrumentType.KANUN -> Icons.Rounded.MusicNote
    InstrumentType.TANBUR -> Icons.Rounded.MusicNote
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MakamKeyboardSheet(
    makam: Makam,
    synthSettings: SynthSettings,
    playbackState: PlaybackUiState,
    referenceA4Hz: Double,
    ahenkOffsetKoma: Int,
    onSelectInstrument: (InstrumentType) -> Unit,
    onStartKeyboard: () -> Unit,
    onStopKeyboard: () -> Unit,
    onKeyPress: (relKoma: Int, isSlide: Boolean) -> Unit,
    onKeyRelease: (relKoma: Int) -> Unit,
    onPlaySampleSeyir: (Makam) -> Unit,
    onToggleDrone: (Makam) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    DisposableEffect(Unit) {
        onStartKeyboard()
        onDispose {
            onStopKeyboard()
        }
    }

    val scaleDegrees = remember(makam.id, makam.dizi) {
        if (makam.dizi.isNotEmpty()) makam.dizi.distinct().sorted()
        else listOf(0, 9, 17, 22, 31, 40, 48, 53)
    }

    var pressedKoma by remember { mutableStateOf<Int?>(null) }
    var rowWidthPx by remember { mutableIntStateOf(1) }

    val activeKomaFromSeyir = if (playbackState.isPlayingSeyir && playbackState.playingMakamId == makam.id) {
        playbackState.activeKoma
    } else null

    val displayedKoma = pressedKoma ?: activeKomaFromSeyir
    val baseKarar = makam.varsayilanKararPerde + ahenkOffsetKoma

    val displayedPerdeName = remember(displayedKoma, baseKarar) {
        displayedKoma?.let { rel ->
            val abs = ((baseKarar + rel) % KomaSystem.KOMAS_PER_OCTAVE + KomaSystem.KOMAS_PER_OCTAVE) %
                KomaSystem.KOMAS_PER_OCTAVE
            KomaSystem.getPerdeName(abs)
        }
    }
    val displayedHz = remember(displayedKoma, makam, referenceA4Hz, ahenkOffsetKoma) {
        displayedKoma?.let { rel ->
            SeyirComposer.noteToHz(makam, rel, referenceA4Hz, ahenkOffsetKoma)
        }
    }

    val isThisSeyirPlaying = playbackState.isPlayingSeyir && playbackState.playingMakamId == makam.id

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianSurface,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${makam.ad} · Etkileşimli Klavye",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Karar: ${KomaSystem.getTonicName(makam.varsayilanKararPerde)} · ${scaleDegrees.size} perde (53-koma)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MutedStoneText
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_keyboard_sheet")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Klavyeyi kapat", tint = MutedStoneText)
                }
            }

            // Quick Instrument Selector Strip
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(InstrumentType.entries) { inst ->
                    val selected = synthSettings.instrument == inst
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectInstrument(inst) },
                        leadingIcon = {
                            Icon(
                                imageVector = instrumentIcon(inst),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(
                                text = inst.label,
                                style = MaterialTheme.typography.labelLarge
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = BrassGoldContainer,
                            selectedLabelColor = BrassGold,
                            selectedLeadingIconColor = BrassGold
                        ),
                        modifier = Modifier.testTag("kbd_inst_${inst.name.lowercase()}")
                    )
                }
            }

            // Active Perde Readout Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = ObsidianBg,
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianOutlineSubtle)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = displayedPerdeName ?: "Bir perdeye dokunun",
                            style = MaterialTheme.typography.titleLarge,
                            color = if (displayedPerdeName != null) BrassGold else MutedStoneText
                        )
                        Text(
                            text = if (synthSettings.instrument.supportsGlissando) {
                                "Parmağınızı kaydırarak komalı glissando yapın"
                            } else {
                                "Akortlu çoklu tuş çalımı aktif"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = DimSlateText
                        )
                    }
                    if (displayedKoma != null && displayedHz != null) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "+${displayedKoma} koma",
                                style = MaterialTheme.typography.labelLarge,
                                color = IznikTurquoise
                            )
                            Text(
                                text = "${String.format(Locale.US, "%.1f", displayedHz)} Hz",
                                style = MaterialTheme.typography.labelSmall,
                                color = MutedStoneText
                            )
                        }
                    }
                }
            }

            // Color Legend
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendDot("Karar", BrassGold)
                LegendDot("Güçlü", IznikTurquoise)
                LegendDot("Ayırt edici", AnatolianRose)
            }

            // Interactive Touch + Drag Glissando Keyboard Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(168.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(ObsidianBg)
                    .padding(6.dp)
                    .onSizeChanged { rowWidthPx = it.width.coerceAtLeast(1) }
                    .pointerInput(scaleDegrees, makam.id, synthSettings.instrument) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val count = scaleDegrees.size
                            fun indexAt(x: Float): Int {
                                return ((x / rowWidthPx.toFloat()) * count).toInt().coerceIn(0, count - 1)
                            }

                            var currentIdx = indexAt(down.position.x)
                            var currentKoma = scaleDegrees[currentIdx]
                            pressedKoma = currentKoma
                            onKeyPress(currentKoma, false)
                            down.consume()

                            val pointerId = down.id
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                if (!change.pressed) {
                                    onKeyRelease(currentKoma)
                                    pressedKoma = null
                                    change.consume()
                                    break
                                }
                                val nextIdx = indexAt(change.position.x)
                                if (nextIdx != currentIdx) {
                                    val prevKoma = currentKoma
                                    val nextKoma = scaleDegrees[nextIdx]
                                    if (!synthSettings.instrument.supportsGlissando) {
                                        onKeyRelease(prevKoma)
                                    }
                                    currentIdx = nextIdx
                                    currentKoma = nextKoma
                                    pressedKoma = nextKoma
                                    onKeyPress(nextKoma, true)
                                }
                                change.consume()
                            }
                        }
                    },
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                scaleDegrees.forEach { relKoma ->
                    val absKoma = ((baseKarar + relKoma) % KomaSystem.KOMAS_PER_OCTAVE + KomaSystem.KOMAS_PER_OCTAVE) %
                        KomaSystem.KOMAS_PER_OCTAVE
                    val perdeName = KomaSystem.getPerdeName(absKoma)
                    val isKarar = relKoma == 0 || relKoma == 53
                    val isGuclu = relKoma == makam.guclu
                    val isDistinct = makam.ayirtedici.contains(relKoma)
                    val isActive = pressedKoma == relKoma || activeKomaFromSeyir == relKoma

                    val accentColor = when {
                        isKarar -> BrassGold
                        isGuclu -> IznikTurquoise
                        isDistinct -> AnatolianRose
                        else -> MutedStoneText
                    }
                    val activeBg = when {
                        isKarar -> BrassGoldContainer
                        isGuclu -> IznikContainer
                        isDistinct -> AnatolianRoseContainer
                        else -> ObsidianSurfaceHigh
                    }

                    val bgColor by animateColorAsState(
                        targetValue = if (isActive) activeBg else ObsidianSurfaceHigh,
                        label = "key_bg"
                    )
                    val scale by animateFloatAsState(
                        targetValue = if (isActive) 0.96f else 1f,
                        animationSpec = spring(stiffness = Spring.StiffnessHigh),
                        label = "key_scale"
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(156.dp)
                            .scale(scale)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        if (isActive) accentColor.copy(alpha = 0.28f) else bgColor,
                                        bgColor
                                    )
                                )
                            )
                            .border(
                                width = if (isActive) 2.dp else 1.dp,
                                color = if (isActive) accentColor else accentColor.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(14.dp)
                            )
                            .semantics {
                                contentDescription = "$perdeName, artı $relKoma koma"
                            }
                            .padding(vertical = 10.dp, horizontal = 2.dp),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.height(136.dp)
                        ) {
                            // Top role dot
                            Box(
                                modifier = Modifier
                                    .size(if (isKarar || isGuclu || isDistinct) 8.dp else 5.dp)
                                    .background(
                                        if (isKarar || isGuclu || isDistinct) accentColor else DimSlateText,
                                        CircleShape
                                    )
                            )
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = perdeName.take(6),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (isActive || isKarar) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (isActive) accentColor else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "+$relKoma",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isActive) accentColor else DimSlateText,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Studio Controls: Drone + Sample Seyir
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onToggleDrone(makam) },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("kbd_drone_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (playbackState.isDroneActive) BrassGold else MaterialTheme.colorScheme.onSurface
                    ),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        if (playbackState.isDroneActive) BrassGold else ObsidianOutlineSubtle
                    )
                ) {
                    Icon(
                        imageVector = if (playbackState.isDroneActive) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (playbackState.isDroneActive) "Demi Durdur" else "Karar Dem",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                Button(
                    onClick = { onPlaySampleSeyir(makam) },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("kbd_seyir_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isThisSeyirPlaying) AnatolianRose else BrassGold,
                        contentColor = if (isThisSeyirPlaying) Color.White else OnBrassGold
                    )
                ) {
                    Icon(
                        imageVector = if (isThisSeyirPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isThisSeyirPlaying) "Durdur" else "Örnek Seyir",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, CircleShape)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MutedStoneText
        )
    }
}
