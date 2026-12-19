package com.example.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.AppSettings
import com.example.data.Makam
import com.example.data.PersonalTemplate
import com.example.ui.AnalysisMode
import com.example.ui.LiveUiState
import com.example.ui.components.KomaHistogramChart
import com.example.ui.theme.AnatolianRose
import com.example.ui.theme.BrassGold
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
import java.util.Locale

@Composable
fun TeachScreen(
    state: LiveUiState,
    settings: AppSettings,
    makams: List<Makam>,
    personalTemplates: Map<String, PersonalTemplate>,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onStartTeach: (Makam, Int) -> Unit,
    onFinishTeach: () -> Unit,
    onStartCalibration: () -> Unit,
    onStopAny: () -> Unit,
    onResetCalibration: () -> Unit,
    onCreateCustomMakam: (String, (Makam) -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedMakamId by remember { mutableStateOf(makams.firstOrNull()?.id ?: "rast") }
    val selectedMakam = makams.find { it.id == selectedMakamId } ?: makams.firstOrNull()
    var goalSec by remember { mutableIntStateOf(60) }
    var showAddDialog by remember { mutableStateOf(false) }

    val isTeaching = state.mode == AnalysisMode.TEACH
    val isCalibrating = state.mode == AnalysisMode.CALIBRATION

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Öğret & Kalibre Et",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Makam seçip 1–2 dk okuyarak kişisel şablonunu güçlendir. Kayıtlar cihazda kalır.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedStoneText
                )
            }
        }

        // Personal Teach Mode Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ObsidianSurface, RoundedCornerShape(22.dp))
                    .border(1.dp, ObsidianOutlineSubtle, RoundedCornerShape(22.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.School, contentDescription = null, tint = BrassGold)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Kişisel Makam Öğretimi",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    TextButton(
                        onClick = { showAddDialog = true },
                        modifier = Modifier.testTag("teach_add_custom_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Yeni Makam")
                    }
                }

                // Horizontal Makam selector
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(makams, key = { it.id }) { m ->
                        val tpl = personalTemplates[m.id]
                        val isSelected = selectedMakam?.id == m.id
                        FilterChip(
                            selected = isSelected,
                            onClick = { if (!isTeaching) selectedMakamId = m.id },
                            label = {
                                Text(
                                    text = if (tpl?.isWellKnown == true) "★ ${m.ad}" else m.ad,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = BrassGoldContainer,
                                selectedLabelColor = BrassGold
                            )
                        )
                    }
                }

                // Selected makam personal stats
                if (selectedMakam != null) {
                    val tpl = personalTemplates[selectedMakam.id]
                    val minLearned = ((tpl?.totalDurationSec ?: 0.0) / 60.0)
                    val personalWeight = if (tpl != null && tpl.totalDurationSec >= 5.0) {
                        if (selectedMakam.dizi.isEmpty()) 100
                        else ((0.50 + (minLearned / 20.0) * 0.20).coerceIn(0.50, 0.70) * 100).toInt()
                    } else 0

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianSurfaceHigh, RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selectedMakam.ad,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (tpl != null) {
                                    "${tpl.sessionCount} oturum · ${String.format(Locale.US, "%.1f", minLearned)} dk · Kişisel ağırlık %$personalWeight"
                                } else {
                                    "Henüz kişisel kayıt yok (yalnızca teorik şablon)"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MutedStoneText
                            )
                        }
                        if (tpl?.isWellKnown == true) {
                            Icon(
                                Icons.Rounded.Verified,
                                contentDescription = "İyi tanınıyor",
                                tint = EmeraldConfirm
                            )
                        }
                    }

                    // Duration goal selector
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(60 to "1 dk", 90 to "1.5 dk", 120 to "2 dk").forEach { (sec, label) ->
                            FilterChip(
                                selected = goalSec == sec,
                                onClick = { if (!isTeaching) goalSec = sec },
                                label = { Text(label) }
                            )
                        }
                    }

                    if (isTeaching) {
                        val prog = (state.teachElapsedSec.toFloat() / goalSec.toFloat()).coerceIn(0f, 1f)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Kayıt: ${state.teachElapsedSec} / $goalSec sn",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = BrassGold
                                )
                                Text(
                                    text = state.currentReading?.perdeName ?: "—",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = IznikTurquoise
                                )
                            }
                            LinearProgressIndicator(
                                progress = { prog },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(99.dp)),
                                color = BrassGold,
                                trackColor = ObsidianSurfaceHigh
                            )
                            KomaHistogramChart(
                                histogram106 = state.liveHistogram,
                                theoreticalScaleKomas = selectedMakam.dizi,
                                title = "Canlı Kişisel Şablon"
                            )
                        }
                    } else if (tpl != null) {
                        KomaHistogramChart(
                            histogram106 = tpl.histogram,
                            theoreticalScaleKomas = selectedMakam.dizi,
                            title = "Kayıtlı ${selectedMakam.ad} Şablonu"
                        )
                    }

                    Button(
                        onClick = {
                            if (isTeaching) {
                                onFinishTeach()
                            } else if (!hasMicPermission) {
                                onRequestMicPermission()
                            } else {
                                onStartTeach(selectedMakam, goalSec)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("teach_start_stop_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isTeaching) EmeraldConfirm else BrassGold,
                            contentColor = OnBrassGold
                        )
                    ) {
                        Icon(
                            imageVector = if (isTeaching) Icons.Rounded.CheckCircle else Icons.Rounded.Mic,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isTeaching) "Bitir ve Şablonu Kaydet" else "${selectedMakam.ad} Öğretmeyi Başlat",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }
        }

        // 20-second Free Singing Calibration Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ObsidianSurface, RoundedCornerShape(22.dp))
                    .border(1.dp, ObsidianOutlineSubtle, RoundedCornerShape(22.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, tint = IznikTurquoise)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Ses Aralığı & Sapma Kalibrasyonu (20 sn)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = "20 saniye serbest okuyun. Ortalama koma sapma eğiliminiz (ör. Segâh'ı yüksek okuma) otomatik ölçülüp skorlamada telafi edilir.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedStoneText
                )

                if (settings.isCalibrated) {
                    val sign = if (settings.calibrationBiasKoma >= 0) "+" else ""
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(IznikContainer, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Aktif Sapma Telafisi: $sign${String.format(Locale.US, "%.2f", settings.calibrationBiasKoma)} k",
                                style = MaterialTheme.typography.labelLarge,
                                color = IznikTurquoise
                            )
                            Text(
                                text = "Aralık: ${settings.calibratedMinHz.toInt()} Hz – ${settings.calibratedMaxHz.toInt()} Hz",
                                style = MaterialTheme.typography.labelSmall,
                                color = MutedStoneText
                            )
                        }
                        TextButton(onClick = onResetCalibration) {
                            Text("Sıfırla", color = AnatolianRose)
                        }
                    }
                }

                if (isCalibrating) {
                    LinearProgressIndicator(
                        progress = { (state.calibrationElapsedSec / 20f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(99.dp)),
                        color = IznikTurquoise,
                        trackColor = ObsidianSurfaceHigh
                    )
                    Text(
                        text = "Serbest okuyun… ${state.calibrationElapsedSec}/20 sn · ${state.currentReading?.perdeName ?: "—"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = IznikTurquoise
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (isCalibrating) {
                            onStopAny()
                        } else if (!hasMicPermission) {
                            onRequestMicPermission()
                        } else {
                            onStartCalibration()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("calibration_button"),
                    shape = RoundedCornerShape(16.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, IznikTurquoise.copy(alpha = 0.6f))
                ) {
                    Icon(
                        imageVector = if (isCalibrating) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = if (isCalibrating) AnatolianRose else IznikTurquoise
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isCalibrating) "Kalibrasyonu Durdur" else "20 sn Serbest Kalibrasyon Başlat",
                        color = if (isCalibrating) AnatolianRose else IznikTurquoise
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = ObsidianSurfaceHigh,
            title = { Text("Yeni Kişisel Makam Ekle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Bu makam boş teorik diziyle başlar ve tamamen sizin okuyuşunuzdan öğrenilir.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedStoneText
                    )
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Makam adı (ör. Acemkürdî)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = newName.isNotBlank(),
                    onClick = {
                        onCreateCustomMakam(newName) { created ->
                            selectedMakamId = created.id
                        }
                        showAddDialog = false
                    }
                ) { Text("Ekle") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("İptal") }
            }
        )
    }
}
