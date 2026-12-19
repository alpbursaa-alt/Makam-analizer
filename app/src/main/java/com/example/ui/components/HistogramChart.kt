package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.example.dsp.KomaSystem
import com.example.ui.theme.BrassGold
import com.example.ui.theme.DimSlateText
import com.example.ui.theme.IznikTurquoise
import com.example.ui.theme.MutedStoneText
import com.example.ui.theme.ObsidianOutlineSubtle
import com.example.ui.theme.ObsidianSurface

/**
 * Compact 53-koma pitch-class energy histogram with optional theoretical scale degree markers.
 */
@Composable
fun KomaHistogramChart(
    histogram106: DoubleArray,
    theoreticalScaleKomas: List<Int> = emptyList(),
    title: String = "Perde Dağılımı (53 Koma)",
    modifier: Modifier = Modifier
) {
    // Collapse 106 half-koma bins into 53 koma bars for crisp mobile visualization
    val bars = DoubleArray(KomaSystem.KOMAS_PER_OCTAVE)
    for (i in histogram106.indices) {
        val k = (i / 2) % KomaSystem.KOMAS_PER_OCTAVE
        bars[k] += histogram106[i]
    }
    val maxBar = (bars.maxOrNull() ?: 0.0).coerceAtLeast(1e-6)
    val scaleSet = theoreticalScaleKomas.map { KomaSystem.wrapKomaInt(it) }.toSet()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(ObsidianSurface, RoundedCornerShape(16.dp))
            .border(1.dp, ObsidianOutlineSubtle, RoundedCornerShape(16.dp))
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MutedStoneText,
                modifier = Modifier.weight(1f)
            )
            if (scaleSet.isNotEmpty()) {
                Text(
                    text = "● Dizi perdesi",
                    style = MaterialTheme.typography.labelSmall,
                    color = IznikTurquoise
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
        ) {
            val barW = size.width / KomaSystem.KOMAS_PER_OCTAVE.toFloat()
            val usableH = size.height - 8.dp.toPx()

            for (k in 0 until KomaSystem.KOMAS_PER_OCTAVE) {
                val frac = (bars[k] / maxBar).toFloat().coerceIn(0f, 1f)
                val barH = (frac * usableH).coerceAtLeast(if (bars[k] > 0.0) 2.dp.toPx() else 0f)
                val x = k * barW
                val isScale = k in scaleSet

                if (isScale) {
                    drawCircle(
                        color = IznikTurquoise.copy(alpha = 0.85f),
                        radius = 2.dp.toPx(),
                        center = Offset(x + barW * 0.5f, size.height - 2.dp.toPx())
                    )
                }

                if (barH > 0f) {
                    drawRoundRect(
                        color = if (isScale) IznikTurquoise else BrassGold.copy(alpha = 0.85f),
                        topLeft = Offset(x + 0.5.dp.toPx(), usableH - barH),
                        size = Size((barW - 1.dp.toPx()).coerceAtLeast(1f), barH),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            Text("0", style = MaterialTheme.typography.labelSmall, color = DimSlateText, modifier = Modifier.weight(1f))
            Text("17 (Segâh)", style = MaterialTheme.typography.labelSmall, color = DimSlateText, modifier = Modifier.weight(1f))
            Text("31 (Nevâ)", style = MaterialTheme.typography.labelSmall, color = DimSlateText, modifier = Modifier.weight(1f))
            Text("53", style = MaterialTheme.typography.labelSmall, color = DimSlateText)
        }
    }
}
