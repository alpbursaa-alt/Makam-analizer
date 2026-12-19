package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AnalysisProfile
import com.example.data.AppSettings
import com.example.data.JsonCodec
import com.example.data.PersonalTemplate
import com.example.data.PitchEngineMode
import com.example.data.db.LearningEventEntity
import com.example.data.db.SessionEntity
import com.example.data.formatDurationMmSs
import com.example.dsp.KomaSystem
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun HistorySettingsScreen(
    settings: AppSettings,
    sessions: List<SessionEntity>,
    personalTemplates: Map<String, PersonalTemplate>,
    learningEvents: List<LearningEventEntity>,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onDeleteSession: (SessionEntity) -> Unit,
    onDeleteLearningEvent: (LearningEventEntity) -> Unit,
    onClearAllLearning: () -> Unit,
    onResetDefaultMakams: () -> Unit,
    onExportSessionsJson: () -> Unit,
    onExportLearningJson: () -> Unit,
    modifier: Modifier = Modifier
) {
    var tabIndex by remember { mutableIntStateOf(0) }
    var showResetConfirm by remember { mutableStateOf(false) }
    val selectedCompareIds = remember { mutableStateListOf<Long>() }
    val dateFmt = remember { SimpleDateFormat("dd MMM HH:mm", Locale.forLanguageTag("tr")) }

    Column(modifier = modifier.fillMaxSize()) {
        PrimaryTabRow(
            selectedTabIndex = tabIndex,
            containerColor = ObsidianSurface,
            contentColor = BrassGold
        ) {
            Tab(
                selected = tabIndex == 0,
                onClick = { tabIndex = 0 },
                text = { Text("Oturumlar") },
                icon = { Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
            Tab(
                selected = tabIndex == 1,
                onClick = { tabIndex = 1 },
                text = { Text("Öğrenme") },
                icon = { Icon(Icons.Rounded.School, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
            Tab(
                selected = tabIndex == 2,
                onClick = { tabIndex = 2 },
                text = { Text("Ayarlar") },
                icon = { Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
        }

        when (tabIndex) {
            // 1. OTURUMLAR
            0 -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Kayıtlı İcralar (${sessions.size})",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (sessions.isNotEmpty()) {
                            OutlinedButton(
                                onClick = onExportSessionsJson,
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("JSON")
                            }
                        }
                    }
                }

                if (selectedCompareIds.size == 2) {
                    val sA = sessions.find { it.id == selectedCompareIds[0] }
                    val sB = sessions.find { it.id == selectedCompareIds[1] }
                    if (sA != null && sB != null) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(ObsidianSurfaceHigh, RoundedCornerShape(18.dp))
                                    .border(1.dp, IznikTurquoise.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.AutoMirrored.Rounded.CompareArrows, contentDescription = null, tint = IznikTurquoise)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Oturum Karşılaştırması", style = MaterialTheme.typography.titleMedium)
                                    }
                                    TextButton(onClick = { selectedCompareIds.clear() }) { Text("Kapat") }
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(sA.primaryMakamName, style = MaterialTheme.typography.labelLarge, color = BrassGold)
                                        Text("${formatDurationMmSs(sA.durationMs)} · Sapma ${String.format(Locale.US, "%.2f", sA.avgAbsDeviation)} k", style = MaterialTheme.typography.labelSmall, color = MutedStoneText)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(sB.primaryMakamName, style = MaterialTheme.typography.labelLarge, color = IznikTurquoise)
                                        Text("${formatDurationMmSs(sB.durationMs)} · Sapma ${String.format(Locale.US, "%.2f", sB.avgAbsDeviation)} k", style = MaterialTheme.typography.labelSmall, color = MutedStoneText)
                                    }
                                }
                                KomaHistogramChart(
                                    histogram106 = remember(sA.histogramJson) { JsonCodec.jsonToDoubleArray(sA.histogramJson) },
                                    title = "1) ${sA.primaryMakamName} (${dateFmt.format(Date(sA.startedAtMs))})"
                                )
                                KomaHistogramChart(
                                    histogram106 = remember(sB.histogramJson) { JsonCodec.jsonToDoubleArray(sB.histogramJson) },
                                    title = "2) ${sB.primaryMakamName} (${dateFmt.format(Date(sB.startedAtMs))})"
                                )
                            }
                        }
                    }
                }

                if (sessions.isEmpty()) {
                    item {
                        EmptyStateCard("Henüz tamamlanmış oturum yok. Canlı mikrofon veya ses dosyası analizinden sonra icra özetleri burada saklanır.")
                    }
                } else {
                    items(sessions, key = { it.id }) { s ->
                        val mods = remember(s.modulationsJson) { JsonCodec.jsonToModulations(s.modulationsJson) }
                        val segs = remember(s.segmentsJson) { JsonCodec.jsonToSegments(s.segmentsJson) }
                        val isSelectedForCompare = s.id in selectedCompareIds
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ObsidianSurface, RoundedCornerShape(18.dp))
                                .border(
                                    1.dp,
                                    if (isSelectedForCompare) IznikTurquoise else ObsidianOutlineSubtle,
                                    RoundedCornerShape(18.dp)
                                )
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${s.primaryMakamName} · ${s.primaryTonicName}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = BrassGold
                                    )
                                    Text(
                                        text = "${dateFmt.format(Date(s.startedAtMs))} · ${formatDurationMmSs(s.durationMs)} · ${if (s.sourceType == "file") "Dosya" else "Mikrofon"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MutedStoneText
                                    )
                                }
                                if (sessions.size >= 2) {
                                    FilterChip(
                                        selected = isSelectedForCompare,
                                        onClick = {
                                            if (isSelectedForCompare) {
                                                selectedCompareIds.remove(s.id)
                                            } else {
                                                if (selectedCompareIds.size >= 2) selectedCompareIds.removeAt(0)
                                                selectedCompareIds.add(s.id)
                                            }
                                        },
                                        label = { Text("Kıyas", style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                                IconButton(onClick = { onDeleteSession(s) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.cd_delete_item), tint = DimSlateText)
                                }
                            }
                            if (segs.size > 1) {
                                Text(
                                    text = segs.joinToString(" → ") { it.confirmedMakamName ?: it.detectedMakamName },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = IznikTurquoise
                                )
                            }
                            Text(
                                text = "Ort. sapma: ${String.format(Locale.US, "%.2f", s.avgAbsDeviation)} k · ${mods.size} geçki",
                                style = MaterialTheme.typography.labelSmall,
                                color = DimSlateText
                            )
                        }
                    }
                }
            }

            // 2. ÖĞRENME GEÇMİŞİ
            1 -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Öğrenme Geçmişi",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row {
                            OutlinedButton(
                                onClick = onExportLearningJson,
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text("Dışa Aktar")
                            }
                        }
                    }
                }

                // Per-makam summary cards
                if (personalTemplates.isNotEmpty()) {
                    item {
                        Text("Makam Bazlı Özet", style = MaterialTheme.typography.labelLarge, color = MutedStoneText)
                    }
                    items(personalTemplates.values.sortedByDescending { it.totalDurationSec }) { tpl ->
                        val name = learningEvents.firstOrNull { it.makamId == tpl.makamId }?.makamName ?: tpl.makamId
                        val totalMin = tpl.totalDurationSec / 60.0
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ObsidianSurface, RoundedCornerShape(16.dp))
                                .border(1.dp, ObsidianOutlineSubtle, RoundedCornerShape(16.dp))
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                                    if (tpl.isWellKnown) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Row(
                                            modifier = Modifier
                                                .background(EmeraldContainer, RoundedCornerShape(99.dp))
                                                .padding(horizontal = 7.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Rounded.Verified, contentDescription = null, tint = EmeraldConfirm, modifier = Modifier.size(12.dp))
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text("5+ dk", style = MaterialTheme.typography.labelSmall, color = EmeraldConfirm)
                                        }
                                    }
                                }
                                Text(
                                    text = "${tpl.sessionCount} kayıt · ${String.format(Locale.US, "%.1f", totalMin)} dk · Son: ${dateFmt.format(Date(tpl.lastUpdatedMs))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MutedStoneText
                                )
                            }
                        }
                    }
                }

                item {
                    Text(
                        text = "Tekil Kayıtlar (${learningEvents.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MutedStoneText,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }

                if (learningEvents.isEmpty()) {
                    item {
                        EmptyStateCard("Henüz kişisel öğrenme verisi yok. Oturum sonunda [Doğru] onayladığınız veya Öğret modunda kaydettiğiniz icralar burada görünür.")
                    }
                } else {
                    items(learningEvents, key = { it.id }) { ev ->
                        val srcLabel = when (ev.source) {
                            "duzeltme" -> "Düzeltme (×2)"
                            "ogret" -> "Öğret modu (×1.5)"
                            else -> "Onay (×1)"
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ObsidianSurface, RoundedCornerShape(14.dp))
                                .border(1.dp, ObsidianOutlineSubtle, RoundedCornerShape(14.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ev.makamName, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                                Text(
                                    text = "$srcLabel · ${ev.durationSec.roundToInt()} sn · ${dateFmt.format(Date(ev.createdAtMs))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MutedStoneText
                                )
                            }
                            IconButton(
                                onClick = { onDeleteLearningEvent(ev) },
                                modifier = Modifier.testTag("delete_learning_event_${ev.id}")
                            ) {
                                Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.cd_delete_item), tint = AnatolianRose)
                            }
                        }
                    }
                }
            }

            // 3. AYARLAR
            2 -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    SettingCard(title = "Referans Diyapazon (A4 = ${settings.referenceA4Hz.roundToInt()} Hz)") {
                        Slider(
                            value = settings.referenceA4Hz.toFloat(),
                            onValueChange = { v -> onUpdateSettings { it.copy(referenceA4Hz = v.roundToInt().toDouble()) } },
                            valueRange = 415f..460f,
                            colors = SliderDefaults.colors(thumbColor = BrassGold, activeTrackColor = BrassGold)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(432.0, 440.0, 442.0).forEach { hz ->
                                FilterChip(
                                    selected = settings.referenceA4Hz.roundToInt() == hz.toInt(),
                                    onClick = { onUpdateSettings { it.copy(referenceA4Hz = hz) } },
                                    label = { Text("${hz.toInt()} Hz") }
                                )
                            }
                        }
                    }
                }

                item {
                    SettingCard(title = "Ahenk Ayarı (${settings.ahenk.label})") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(KomaSystem.Ahenk.entries) { ah ->
                                FilterChip(
                                    selected = settings.ahenk == ah,
                                    onClick = { onUpdateSettings { it.copy(ahenk = ah) } },
                                    label = { Text("${ah.label}") }
                                )
                            }
                        }
                        Text(
                            text = "Aktif ofset: ${settings.ahenk.noteDesc} (${settings.ahenk.offsetKoma} koma)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedStoneText
                        )
                    }
                }

                item {
                    SettingCard(title = "Algılama Hassasiyeti (Güven ≥ %${(settings.confidenceThreshold * 100).roundToInt()})") {
                        Slider(
                            value = settings.confidenceThreshold.toFloat(),
                            onValueChange = { v -> onUpdateSettings { it.copy(confidenceThreshold = v.toDouble()) } },
                            valueRange = 0.50f..0.88f,
                            colors = SliderDefaults.colors(thumbColor = IznikTurquoise, activeTrackColor = IznikTurquoise)
                        )
                        Text(
                            text = "Yüksek değer nefes ve gürültüyü daha sıkı eler.",
                            style = MaterialTheme.typography.labelSmall,
                            color = DimSlateText
                        )
                    }
                }

                item {
                    SettingCard(title = "Analiz Pencereleri") {
                        Text(
                            "Kısa pencere (geçki): ${String.format(Locale.US, "%.0f", settings.shortWindowSec)} sn",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Slider(
                            value = settings.shortWindowSec.toFloat(),
                            onValueChange = { v -> onUpdateSettings { it.copy(shortWindowSec = v.toDouble()) } },
                            valueRange = 2f..8f
                        )
                        Text(
                            "Uzun pencere (ana makam): ${String.format(Locale.US, "%.0f", settings.longWindowSec)} sn",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Slider(
                            value = settings.longWindowSec.toFloat(),
                            onValueChange = { v -> onUpdateSettings { it.copy(longWindowSec = v.toDouble()) } },
                            valueRange = 12f..40f
                        )
                    }
                }

                item {
                    SettingCard(title = "Ses Aralığı") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            KomaSystem.VoiceRange.entries.forEach { vr ->
                                FilterChip(
                                    selected = settings.voiceRange == vr,
                                    onClick = { onUpdateSettings { it.copy(voiceRange = vr) } },
                                    label = { Text(vr.label) }
                                )
                            }
                        }
                    }
                }

                item {
                    SettingCard(title = "Perde Algılama Motoru") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PitchEngineMode.entries.forEach { m ->
                                FilterChip(
                                    selected = settings.pitchEngineMode == m,
                                    onClick = { onUpdateSettings { it.copy(pitchEngineMode = m) } },
                                    label = { Text(if (m == PitchEngineMode.PYIN_FAST) "pYIN · Vokal" else "Harmonik · Çalgı") }
                                )
                            }
                        }
                        Text(
                            text = settings.pitchEngineMode.desc,
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedStoneText
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text("Vibrato / nağme yumuşatma", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Gırtlak nağmelerinde ibrenin titremesini azaltır.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DimSlateText
                                )
                            }
                            Switch(
                                checked = settings.vibratoSmoothing,
                                onCheckedChange = { checked -> onUpdateSettings { it.copy(vibratoSmoothing = checked) } }
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("Yumuşatma & Kararlılık Profili", style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AnalysisProfile.entries.forEach { profile ->
                                FilterChip(
                                    selected = settings.analysisProfile == profile,
                                    onClick = { onUpdateSettings { it.copy(analysisProfile = profile) } },
                                    label = { Text(profile.label) },
                                    modifier = Modifier.testTag("settings_profile_${profile.name.lowercase()}")
                                )
                            }
                        }
                        Text(
                            text = "${settings.analysisProfile.shortDesc} · Kilitlenme ${settings.analysisProfile.initialWarmupMs / 1000.0} sn · Geçki ${settings.analysisProfile.modulationHoldMs / 1000.0} sn",
                            style = MaterialTheme.typography.labelSmall,
                            color = DimSlateText
                        )
                    }
                }

                item {
                    SettingCard(title = "Gizlilik & Veri") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text("Ham ses kayıtlarını sakla", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "Kapalıyken yalnızca perde histogramı ve etiket saklanır; ses silinir.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MutedStoneText
                                )
                            }
                            Switch(
                                checked = settings.saveRawAudio,
                                onCheckedChange = { checked -> onUpdateSettings { it.copy(saveRawAudio = checked) } }
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onResetDefaultMakams,
                                modifier = Modifier.weight(1f).height(48.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("20 Makamı Sıfırla")
                            }
                            OutlinedButton(
                                onClick = { showResetConfirm = true },
                                modifier = Modifier.weight(1f).height(48.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("Öğrenmeyi Sil", color = AnatolianRose)
                            }
                        }
                    }
                }

                item {
                    Text(
                        text = "Çevrimdışı çalışma: Tüm ses işleme (pYIN) ve makam sınıflandırma cihazınızda çalışır. Sunucuya hiçbir ses veya veri gönderilmez.",
                        style = MaterialTheme.typography.labelSmall,
                        color = DimSlateText,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = ObsidianSurfaceHigh,
            title = { Text("Kişisel şablonlar silinsin mi?") },
            text = { Text("Öğret modu ve icra sonu geri bildirimlerle öğrenilen tüm kişisel şablonlar sıfırlanacaktır.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = AnatolianRose),
                    onClick = {
                        onClearAllLearning()
                        showResetConfirm = false
                    }
                ) { Text("Sıfırla") }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("İptal") }
            }
        )
    }
}

@Composable
private fun SettingCard(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ObsidianSurface, RoundedCornerShape(18.dp))
            .border(1.dp, ObsidianOutlineSubtle, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(text = title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        content()
    }
}

@Composable
private fun EmptyStateCard(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(ObsidianSurface, RoundedCornerShape(16.dp))
            .border(1.dp, ObsidianOutlineSubtle, RoundedCornerShape(16.dp))
            .padding(20.dp)
    ) {
        Text(text = message, style = MaterialTheme.typography.bodyMedium, color = MutedStoneText)
    }
}
