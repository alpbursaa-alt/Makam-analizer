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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Piano
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import com.example.R
import com.example.data.InstrumentType
import com.example.data.Makam
import com.example.data.PersonalTemplate
import com.example.data.PlaybackUiState
import com.example.data.SynthSettings
import com.example.dsp.KomaSystem
import com.example.ui.components.InstrumentStudioPanel
import com.example.ui.components.MakamKeyboardSheet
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MakamDbScreen(
    makams: List<Makam>,
    personalTemplates: Map<String, PersonalTemplate>,
    synthSettings: SynthSettings,
    playbackState: PlaybackUiState,
    referenceA4Hz: Double,
    ahenkOffsetKoma: Int,
    onSelectInstrument: (InstrumentType) -> Unit,
    onUpdateSynth: ((SynthSettings) -> SynthSettings) -> Unit,
    onStopSeyir: () -> Unit,
    onStartKeyboard: () -> Unit,
    onStopKeyboard: () -> Unit,
    onKeyPress: (Makam, Int, Boolean) -> Unit,
    onKeyRelease: (Int) -> Unit,
    onToggleDrone: (Makam?) -> Unit,
    onSaveMakam: (Makam) -> Unit,
    onDeleteCustomMakam: (String) -> Unit,
    onCreateCustomMakam: (String) -> Unit,
    onPlaySampleSeyir: (Makam) -> Unit,
    onApplySuggestedWeights: (Makam) -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
    modifier: Modifier = Modifier
) {
    var query by remember { mutableStateOf("") }
    var editingMakam by remember { mutableStateOf<Makam?>(null) }
    var keyboardMakam by remember { mutableStateOf<Makam?>(null) }
    var showAddCustom by remember { mutableStateOf(false) }

    val filtered = remember(makams, query) {
        if (query.isBlank()) makams
        else makams.filter { it.ad.contains(query.trim(), ignoreCase = true) }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Makam Veri Tabanı",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${makams.size} makam · 53 komalı Arel-Ezgi-Uzdilek",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedStoneText
                        )
                    }
                    IconButton(
                        onClick = { showAddCustom = true },
                        modifier = Modifier.testTag("add_custom_makam_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Yeni makam ekle", tint = BrassGold)
                    }
                }

                // JSON Import / Export Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onImportJson,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("import_makam_json_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("JSON İçe Aktar", style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onExportJson,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("export_makam_json_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("JSON Dışa Aktar", style = MaterialTheme.typography.labelLarge)
                    }
                }

                InstrumentStudioPanel(
                    synthSettings = synthSettings,
                    playbackState = playbackState,
                    onSelectInstrument = onSelectInstrument,
                    onUpdateSynth = onUpdateSynth,
                    onStopSeyir = onStopSeyir
                )

                InstrumentStudioPanel(
                    synthSettings = synthSettings,
                    playbackState = playbackState,
                    onSelectInstrument = onSelectInstrument,
                    onUpdateSynth = onUpdateSynth,
                    onStopSeyir = onStopSeyir
                )

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Makam ara…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.cd_search)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("makam_search_input")
                )
            }
        }

        items(filtered, key = { it.id }) { m ->
            val tpl = personalTemplates[m.id]
            val dotColor = runCatching { Color(m.renkHex.toColorInt()) }.getOrDefault(BrassGold)
            val isThisPlaying = playbackState.isPlayingSeyir && playbackState.playingMakamId == m.id

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ObsidianSurface, RoundedCornerShape(18.dp))
                    .border(
                        width = if (isThisPlaying) 1.5.dp else 1.dp,
                        color = if (isThisPlaying) BrassGold else ObsidianOutlineSubtle,
                        shape = RoundedCornerShape(18.dp)
                    )
                    .clickable { editingMakam = m }
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(dotColor, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = m.ad,
                        style = MaterialTheme.typography.titleLarge,
                        color = if (isThisPlaying) BrassGold else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    if (m.dogrulanmali) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .background(BrassGoldContainer, RoundedCornerShape(99.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = BrassGold, modifier = Modifier.size(12.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Doğrulanmalı", style = MaterialTheme.typography.labelSmall, color = BrassGold)
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    if (m.isCustom) {
                        Box(
                            modifier = Modifier
                                .background(IznikContainer, RoundedCornerShape(99.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text("Kişisel", style = MaterialTheme.typography.labelSmall, color = IznikTurquoise)
                        }
                    }
                    IconButton(
                        onClick = { onPlaySampleSeyir(m) },
                        modifier = Modifier.testTag("play_seyir_${m.id}")
                    ) {
                        Icon(
                            imageVector = if (isThisPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = if (isThisPlaying) "${m.ad} seyir durdur" else "${m.ad} örnek seyir çal",
                            tint = if (isThisPlaying) AnatolianRose else IznikTurquoise,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    IconButton(
                        onClick = { keyboardMakam = m },
                        modifier = Modifier.testTag("open_keyboard_${m.id}")
                    ) {
                        Icon(
                            Icons.Rounded.Piano,
                            contentDescription = "${m.ad} etkileşimli klavyeyi aç",
                            tint = BrassGold,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(onClick = { editingMakam = m }) {
                        Icon(
                            Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.cd_edit_makam),
                            tint = MutedStoneText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Suggest updating theoretical weights once 2+ min personal data is collected
                if (m.dogrulanmali && tpl != null && tpl.totalDurationSec >= 120.0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(BrassGoldContainer, RoundedCornerShape(12.dp))
                            .clickable { onApplySuggestedWeights(m) }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = BrassGold, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Kişisel şablonunla teorik ağırlıkları güncelle →",
                            style = MaterialTheme.typography.labelSmall,
                            color = BrassGold
                        )
                    }
                }

                Text(
                    text = if (m.dizi.isEmpty()) {
                        "Teorik dizi boş · Yalnızca kişisel şablondan tanınır"
                    } else {
                        "Dizi: ${m.dizi.joinToString(", ")} · Güçlü: ${m.guclu} · ${m.seyir}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedStoneText
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (m.ayirtedici.isNotEmpty()) {
                            "Ayırt edici: ${m.ayirtedici.joinToString(", ")} k · Varsayılan karar: ${KomaSystem.getTonicName(m.varsayilanKararPerde)}"
                        } else {
                            "Varsayılan karar: ${KomaSystem.getTonicName(m.varsayilanKararPerde)}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = DimSlateText
                    )
                    if (tpl?.isWellKnown == true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Verified, contentDescription = null, tint = EmeraldConfirm, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                "${(tpl.totalDurationSec / 60).toInt()} dk",
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldConfirm
                            )
                        }
                    }
                }
            }
        }
    }

    editingMakam?.let { target ->
        ModalBottomSheet(
            onDismissRequest = { editingMakam = null },
            containerColor = ObsidianSurfaceHigh
        ) {
            MakamEditSheetContent(
                makam = target,
                onSave = { updated ->
                    onSaveMakam(updated)
                    editingMakam = null
                },
                onDeleteCustom = {
                    onDeleteCustomMakam(target.id)
                    editingMakam = null
                },
                onCancel = { editingMakam = null }
            )
        }
    }

    keyboardMakam?.let { target ->
        MakamKeyboardSheet(
            makam = target,
            synthSettings = synthSettings,
            playbackState = playbackState,
            referenceA4Hz = referenceA4Hz,
            ahenkOffsetKoma = ahenkOffsetKoma,
            onSelectInstrument = onSelectInstrument,
            onStartKeyboard = onStartKeyboard,
            onStopKeyboard = onStopKeyboard,
            onKeyPress = { relKoma, isSlide -> onKeyPress(target, relKoma, isSlide) },
            onKeyRelease = onKeyRelease,
            onPlaySampleSeyir = onPlaySampleSeyir,
            onToggleDrone = { m -> onToggleDrone(m) },
            onDismiss = { keyboardMakam = null }
        )
    }

    keyboardMakam?.let { target ->
        MakamKeyboardSheet(
            makam = target,
            synthSettings = synthSettings,
            playbackState = playbackState,
            referenceA4Hz = referenceA4Hz,
            ahenkOffsetKoma = ahenkOffsetKoma,
            onSelectInstrument = onSelectInstrument,
            onStartKeyboard = onStartKeyboard,
            onStopKeyboard = onStopKeyboard,
            onKeyPress = { relKoma, isSlide -> onKeyPress(target, relKoma, isSlide) },
            onKeyRelease = onKeyRelease,
            onPlaySampleSeyir = onPlaySampleSeyir,
            onToggleDrone = { m -> onToggleDrone(m) },
            onDismiss = { keyboardMakam = null }
        )
    }

    if (showAddCustom) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddCustom = false },
            containerColor = ObsidianSurfaceHigh,
            title = { Text("Yeni Makam Ekle") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Makam adı") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        onCreateCustomMakam(name)
                        showAddCustom = false
                    }
                ) { Text("Ekle") }
            },
            dismissButton = {
                TextButton(onClick = { showAddCustom = false }) { Text("İptal") }
            }
        )
    }
}

@Composable
private fun MakamEditSheetContent(
    makam: Makam,
    onSave: (Makam) -> Unit,
    onDeleteCustom: () -> Unit,
    onCancel: () -> Unit
) {
    var ad by remember { mutableStateOf(makam.ad) }
    var diziText by remember { mutableStateOf(makam.dizi.joinToString(", ")) }
    var agirlikText by remember { mutableStateOf(makam.agirlik.joinToString(", ")) }
    var gucluText by remember { mutableStateOf(makam.guclu.toString()) }
    var ayirtText by remember { mutableStateOf(makam.ayirtedici.joinToString(", ")) }
    var seyir by remember { mutableStateOf(makam.seyir) }
    var dogrulanmali by remember { mutableStateOf(makam.dogrulanmali) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${makam.ad} Düzenle",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (makam.isCustom) {
                IconButton(onClick = onDeleteCustom) {
                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.cd_delete_item), tint = AnatolianRose)
                }
            }
        }

        OutlinedTextField(
            value = ad,
            onValueChange = { ad = it },
            label = { Text("Makam Adı") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = diziText,
            onValueChange = { diziText = it },
            label = { Text("Dizi perdeleri (koma, virgülle)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = agirlikText,
            onValueChange = { agirlikText = it },
            label = { Text("Ağırlıklar (0–1, virgülle)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = gucluText,
                onValueChange = { gucluText = it },
                label = { Text("Güçlü (koma)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = ayirtText,
                onValueChange = { ayirtText = it },
                label = { Text("Ayırt edici") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }

        Text("Seyir yönü", style = MaterialTheme.typography.labelLarge, color = MutedStoneText)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("cikici" to "Çıkıcı", "inici" to "İnici", "cikici-inici" to "Çıkıcı-İnici").forEach { (key, label) ->
                FilterChip(
                    selected = seyir == key,
                    onClick = { seyir = key },
                    label = { Text(label) }
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = dogrulanmali, onCheckedChange = { dogrulanmali = it })
            Text("Doğrulanmalı olarak işaretle", style = MaterialTheme.typography.bodyMedium)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.weight(1f).height(50.dp),
                shape = RoundedCornerShape(14.dp)
            ) { Text("İptal") }

            Button(
                onClick = {
                    val parsedDizi = diziText.split(",").mapNotNull { it.trim().toIntOrNull() }
                    val parsedAgirlik = agirlikText.split(",").mapNotNull { it.trim().toDoubleOrNull()?.coerceIn(0.0, 1.0) }
                    val balancedAgirlik = if (parsedAgirlik.size == parsedDizi.size) parsedAgirlik
                    else parsedDizi.mapIndexed { idx, _ -> if (idx == 0) 1.0 else 0.5 }
                    val parsedAyirt = ayirtText.split(",").mapNotNull { it.trim().toIntOrNull() }
                    val guclu = gucluText.trim().toIntOrNull() ?: makam.guclu
                    onSave(
                        makam.copy(
                            ad = ad.trim().ifBlank { makam.ad },
                            dizi = parsedDizi,
                            agirlik = balancedAgirlik,
                            guclu = guclu,
                            ayirtedici = parsedAyirt,
                            seyir = seyir,
                            dogrulanmali = dogrulanmali
                        )
                    )
                },
                modifier = Modifier.weight(1f).height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BrassGold, contentColor = OnBrassGold)
            ) { Text("Kaydet", fontWeight = FontWeight.Bold) }
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}
