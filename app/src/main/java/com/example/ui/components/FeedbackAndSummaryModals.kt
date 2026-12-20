package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.Makam
import com.example.data.formatDurationMmSs
import com.example.dsp.KomaSystem
import com.example.ui.PendingFeedback
import com.example.ui.SessionSummaryUi
import com.example.ui.theme.AnatolianRose
import com.example.ui.theme.BrassGold
import com.example.ui.theme.BrassGoldContainer
import com.example.ui.theme.EmeraldConfirm
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.IznikTurquoise
import com.example.ui.theme.MutedStoneText
import com.example.ui.theme.ObsidianOutlineSubtle
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.OnBrassGold
import java.util.Locale

/**
 * Post-performance feedback dialog (section 5B).
 * Single or multi-segment verification with touch-only makam correction picker (no speech recognition!).
 * - [Doğru] -> x1 weight
 * - [Yanlış, listeden seçeyim] -> x2 weight (not added to wrong makam)
 * - "Listede yok, yeni makam ekle" -> creates personal-template-only custom makam
 * - [Atla] -> excluded from learning
 */
@Composable
fun PostPerformanceFeedbackDialog(
    feedback: PendingFeedback,
    makams: List<Makam>,
    onSubmit: (Map<String, Pair<Makam, Boolean>>) -> Unit,
    onCreateCustomMakam: (String, (Makam) -> Unit) -> Unit,
    onSkip: () -> Unit
) {
    // segId -> Pair(Makam, wasCorrect)
    val decisions = remember(feedback) { mutableStateMapOf<String, Pair<Makam, Boolean>>() }
    var pickingForSegmentId by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onSkip,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .heightIn(max = 640.dp),
            shape = RoundedCornerShape(26.dp),
            color = ObsidianSurfaceHigh,
            border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianOutlineSubtle)
        ) {
            if (pickingForSegmentId != null) {
                MakamPickerBody(
                    makams = makams,
                    onPick = { chosen ->
                        val segId = pickingForSegmentId!!
                        val seg = feedback.segments.find { it.id == segId }
                        val wasCorrect = seg?.detectedMakamId == chosen.id
                        decisions[segId] = chosen to wasCorrect
                        pickingForSegmentId = null
                    },
                    onCreateNew = { name ->
                        val segId = pickingForSegmentId!!
                        onCreateCustomMakam(name) { created ->
                            decisions[segId] = created to false
                            pickingForSegmentId = null
                        }
                    },
                    onBack = { pickingForSegmentId = null }
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "İcra Sonu Doğrulama",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    val promptText = if (feedback.segments.size == 1) {
                        val mName = feedback.segments.first().detectedMakamName
                        "Bu icrada en çok $mName tespit ettim. Doğru muydu?"
                    } else {
                        val parts = feedback.segments.joinToString(", ") {
                            "${formatDurationMmSs(it.startMs)}-${formatDurationMmSs(it.endMs)} ${it.detectedMakamName}"
                        }
                        "$parts tespit ettim. Doğru mu?"
                    }
                    Text(
                        text = promptText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MutedStoneText
                    )

                    feedback.segments.forEach { seg ->
                        val curDecision = decisions[seg.id]
                        val detectedMakamObj = makams.find { it.id == seg.detectedMakamId }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ObsidianSurface, RoundedCornerShape(16.dp))
                                .border(
                                    1.dp,
                                    when {
                                        curDecision?.second == true -> EmeraldConfirm.copy(alpha = 0.55f)
                                        curDecision?.second == false -> BrassGold.copy(alpha = 0.55f)
                                        else -> ObsidianOutlineSubtle
                                    },
                                    RoundedCornerShape(16.dp)
                                )
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = seg.detectedMakamName,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${formatDurationMmSs(seg.startMs)}–${formatDurationMmSs(seg.endMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MutedStoneText
                                )
                            }

                            if (curDecision != null) {
                                val (chosen, wasCorrect) = curDecision
                                Text(
                                    text = if (wasCorrect) "✓ Onaylandı (×1 ağırlık)" else "→ Düzeltildi: ${chosen.ad} (×2 ağırlık)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (wasCorrect) EmeraldConfirm else BrassGold
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        if (detectedMakamObj != null) {
                                            decisions[seg.id] = detectedMakamObj to true
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("feedback_correct_${seg.id}"),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = EmeraldContainer,
                                        contentColor = EmeraldConfirm
                                    )
                                ) {
                                    Icon(Icons.Rounded.Check, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Doğru")
                                }

                                OutlinedButton(
                                    onClick = { pickingForSegmentId = seg.id },
                                    modifier = Modifier
                                        .weight(1.3f)
                                        .height(48.dp)
                                        .testTag("feedback_wrong_${seg.id}"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Yanlış, seçeyim")
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TextButton(
                            onClick = onSkip,
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("feedback_skip_button")
                        ) {
                            Text("Atla (öğrenme)", color = MutedStoneText)
                        }
                        Button(
                            onClick = { onSubmit(decisions.toMap()) },
                            enabled = decisions.isNotEmpty(),
                            modifier = Modifier
                                .weight(1.2f)
                                .height(50.dp)
                                .testTag("feedback_submit_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BrassGold,
                                contentColor = OnBrassGold
                            )
                        ) {
                            Text("Kaydet & Öğren", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MakamPickerBody(
    makams: List<Makam>,
    onPick: (Makam) -> Unit,
    onCreateNew: (String) -> Unit,
    onBack: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var showCreateField by remember { mutableStateOf(false) }
    var customName by remember { mutableStateOf("") }

    val filtered = remember(makams, search) {
        if (search.isBlank()) makams
        else makams.filter { it.ad.contains(search.trim(), ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Doğru makamı seçin", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onBack) { Text("Geri") }
        }

        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("Makam ara…") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )

        if (showCreateField) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it },
                    label = { Text("Yeni makam adı") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = customName.isNotBlank(),
                    onClick = { onCreateNew(customName) }
                ) { Text("Ekle") }
            }
        } else {
            OutlinedButton(
                onClick = { showCreateField = true },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Listede yok, yeni makam ekle")
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(filtered, key = { it.id }) { m ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ObsidianSurface, RoundedCornerShape(12.dp))
                        .clickable { onPick(m) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(m.ad, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    if (m.isCustom) {
                        Text("Kişisel", style = MaterialTheme.typography.labelSmall, color = IznikTurquoise)
                    }
                }
            }
        }
    }
}

@Composable
fun SessionSummaryDialog(
    summary: SessionSummaryUi,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = ObsidianSurfaceHigh,
            border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianOutlineSubtle)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Oturum Özeti", style = MaterialTheme.typography.headlineMedium)
                    TextButton(onClick = onDismiss) { Text("Kapat") }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BrassGoldContainer, RoundedCornerShape(16.dp))
                        .padding(14.dp)
                ) {
                    Text(
                        text = summary.primaryMakamName,
                        style = MaterialTheme.typography.displayMedium,
                        color = BrassGold
                    )
                    Text(
                        text = "Karar: ${summary.primaryTonicName} · Süre: ${formatDurationMmSs(summary.durationMs)} · Ort. sapma: ${String.format(Locale.US, "%.2f", summary.avgAbsDeviation)} k",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                if (summary.segments.isNotEmpty()) {
                    Text("Makam Sırası", style = MaterialTheme.typography.labelLarge, color = MutedStoneText)
                    summary.segments.forEach { seg ->
                        val label = seg.confirmedMakamName ?: seg.detectedMakamName
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ObsidianSurface, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(label, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${formatDurationMmSs(seg.startMs)}–${formatDurationMmSs(seg.endMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MutedStoneText
                            )
                        }
                    }
                }

                if (summary.modulations.isNotEmpty()) {
                    Text("Geçkiler", style = MaterialTheme.typography.labelLarge, color = MutedStoneText)
                    summary.modulations.forEach { mod ->
                        Text(
                            text = "• ${formatDurationMmSs(mod.timeMs)} — ${mod.fromMakamName} → ${mod.toMakamName}" +
                                if (mod.isReturn) " (dönüş)" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (mod.isReturn) EmeraldConfirm else AnatolianRose
                        )
                    }
                }

                if (summary.usedKomaClasses.isNotEmpty()) {
                    val cleanNames = summary.usedKomaClasses
                        .map { KomaSystem.getPerdeName(it) }
                        .distinct()
                        .take(10)
                        .joinToString(", ")
                    Text(
                        text = "Kullanılan perdeler: $cleanNames",
                        style = MaterialTheme.typography.bodyMedium,
                        color = IznikTurquoise
                    )
                }

                KomaHistogramChart(
                    histogram106 = summary.sessionHistogram,
                    title = "Oturum Perde Dağılımı"
                )

                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrassGold, contentColor = OnBrassGold)
                ) {
                    Text("Tamam", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
