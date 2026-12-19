package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.toColorInt
import com.example.R
import com.example.data.Makam
import com.example.data.TimelinePoint
import com.example.dsp.KomaSystem
import com.example.ui.theme.AnatolianRose
import com.example.ui.theme.BrassGold
import com.example.ui.theme.DimSlateText
import com.example.ui.theme.IznikTurquoise
import com.example.ui.theme.MutedStoneText
import com.example.ui.theme.ObsidianOutlineSubtle
import com.example.ui.theme.ObsidianSurface
import kotlin.math.abs

private data class GuidePerde(val label: String, val koma: Double)

private val TIMELINE_GUIDES = listOf(
    GuidePerde("Gerd", 53.0),
    GuidePerde("Acem", 44.0),
    GuidePerde("Hüs", 40.0),
    GuidePerde("Nevâ", 31.0),
    GuidePerde("Çarg", 22.0),
    GuidePerde("Seg", 17.0),
    GuidePerde("Düg", 9.0),
    GuidePerde("Rast", 0.0)
)

@Composable
fun PitchTimelineCanvas(
    points: List<TimelinePoint>,
    activeMakam: Makam? = null,
    activeTonicKoma: Int = 0,
    playbackCursorFraction: Float? = null,
    modifier: Modifier = Modifier,
    heightDp: Int = 192
) {
    val textMeasurer = rememberTextMeasurer()
    val cd = stringResource(R.string.cd_pitch_timeline)
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, color = DimSlateText)
    val emptyTextStyle = MaterialTheme.typography.bodyMedium.copy(color = DimSlateText)
    val dashedEffect = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f) }

    // Allow subtle horizontal pan to inspect earlier phrases when zoomed/long
    var scrollOffsetPx by remember { mutableFloatStateOf(0f) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(ObsidianSurface, RoundedCornerShape(20.dp))
            .border(1.dp, ObsidianOutlineSubtle, RoundedCornerShape(20.dp))
            .padding(top = 10.dp, bottom = 8.dp, start = 10.dp, end = 10.dp)
            .semantics { contentDescription = cd }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Kayan Perde Çizelgesi",
                style = MaterialTheme.typography.labelLarge,
                color = MutedStoneText
            )
            if (activeMakam != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    LegendDot(BrassGold, "Karar")
                    LegendDot(IznikTurquoise, "Güçlü")
                    LegendDot(AnatolianRose, "Ayırt.")
                }
            } else {
                Text(
                    text = if (points.isEmpty()) "53 koma · oktav içi" else "${points.size} örnek",
                    style = MaterialTheme.typography.labelSmall,
                    color = DimSlateText
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(heightDp.dp)
                .pointerInput(points.size) {
                    detectHorizontalDragGestures { _, dragAmount ->
                        scrollOffsetPx = (scrollOffsetPx + dragAmount).coerceIn(-400f, 400f)
                    }
                }
        ) {
            val leftMargin = 38.dp.toPx()
            val chartW = (size.width - leftMargin - 8.dp.toPx()).coerceAtLeast(10f)
            val topPad = 8.dp.toPx()
            val bottomPad = 8.dp.toPx()
            val chartH = (size.height - topPad - bottomPad).coerceAtLeast(10f)

            val minKoma = -4.0
            val maxKoma = 56.0
            val komaRange = maxKoma - minKoma

            fun yForKoma(k: Double): Float {
                val wrapped = ((k % 53.0) + 53.0) % 53.0
                val norm = ((wrapped - minKoma) / komaRange).coerceIn(0.0, 1.0)
                return topPad + chartH * (1f - norm.toFloat())
            }

            // 1. Translucent makam region bands
            if (points.size >= 2) {
                var bandStart = 0
                while (bandStart < points.size) {
                    val colorHex = points[bandStart].colorHex
                    var bandEnd = bandStart + 1
                    while (bandEnd < points.size && points[bandEnd].colorHex == colorHex) {
                        bandEnd++
                    }
                    val x0 = leftMargin + (bandStart.toFloat() / (points.size - 1).coerceAtLeast(1)) * chartW
                    val x1 = leftMargin + ((bandEnd - 1).coerceAtLeast(bandStart).toFloat() / (points.size - 1).coerceAtLeast(1)) * chartW
                    val bandColor = runCatching { Color(colorHex.toColorInt()) }.getOrDefault(BrassGold)
                    drawRect(
                        color = bandColor.copy(alpha = 0.13f),
                        topLeft = Offset(x0, topPad),
                        size = Size((x1 - x0).coerceAtLeast(2f), chartH)
                    )
                    drawRect(
                        color = bandColor.copy(alpha = 0.72f),
                        topLeft = Offset(x0, topPad),
                        size = Size((x1 - x0).coerceAtLeast(2f), 2.5.dp.toPx())
                    )
                    bandStart = bandEnd
                }
            }

            // 2. Horizontal Arel-Ezgi-Uzdilek perde grid lines
            for (g in TIMELINE_GUIDES) {
                val y = yForKoma(g.koma)
                drawLine(
                    color = ObsidianOutlineSubtle.copy(alpha = 0.8f),
                    start = Offset(leftMargin, y),
                    end = Offset(size.width - 4.dp.toPx(), y),
                    strokeWidth = 0.7.dp.toPx()
                )
                drawText(
                    textMeasurer = textMeasurer,
                    text = g.label,
                    topLeft = Offset(2.dp.toPx(), y - 6.dp.toPx()),
                    style = labelStyle
                )
            }

            // 3. Active Makam Guide Overlay (Karar, Güçlü, Ayırt edici perde!)
            if (activeMakam != null) {
                val kararY = yForKoma(activeTonicKoma.toDouble())
                drawLine(
                    color = BrassGold.copy(alpha = 0.75f),
                    start = Offset(leftMargin, kararY),
                    end = Offset(size.width - 4.dp.toPx(), kararY),
                    strokeWidth = 1.6.dp.toPx(),
                    pathEffect = dashedEffect
                )
                val gucluY = yForKoma(KomaSystem.wrapKomaInt(activeTonicKoma + activeMakam.guclu).toDouble())
                drawLine(
                    color = IznikTurquoise.copy(alpha = 0.75f),
                    start = Offset(leftMargin, gucluY),
                    end = Offset(size.width - 4.dp.toPx(), gucluY),
                    strokeWidth = 1.4.dp.toPx(),
                    pathEffect = dashedEffect
                )
                for (d in activeMakam.ayirtedici) {
                    val dY = yForKoma(KomaSystem.wrapKomaInt(activeTonicKoma + d).toDouble())
                    drawLine(
                        color = AnatolianRose.copy(alpha = 0.65f),
                        start = Offset(leftMargin, dY),
                        end = Offset(size.width - 4.dp.toPx(), dY),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = dashedEffect
                    )
                }
            }

            // 4. Pitch trace
            if (points.isEmpty()) {
                val emptyText = "Okumaya başladığınızda perde çizgisi ve makam rehberi burada akar."
                val measured = textMeasurer.measure(emptyText, emptyTextStyle)
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(
                        leftMargin + (chartW - measured.size.width.toFloat()).coerceAtLeast(0f) / 2f,
                        topPad + (chartH - measured.size.height.toFloat()) / 2f
                    )
                )
            } else {
                val path = Path()
                var started = false
                var prevWrapped = -100.0
                for (i in points.indices) {
                    val p = points[i]
                    val x = leftMargin + (if (points.size > 1) i.toFloat() / (points.size - 1) else 1f) * chartW
                    val wrapped = ((p.continuousKoma % 53.0) + 53.0) % 53.0
                    val y = yForKoma(wrapped)

                    if (!started || abs(wrapped - prevWrapped) > 16.0) {
                        path.moveTo(x, y)
                        started = true
                    } else {
                        path.lineTo(x, y)
                    }
                    prevWrapped = wrapped
                }

                drawPath(
                    path = path,
                    color = BrassGold.copy(alpha = 0.24f),
                    style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    path = path,
                    color = BrassGold,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                val last = points.last()
                val lastX = leftMargin + chartW
                val lastY = yForKoma(last.continuousKoma)
                val headColor = runCatching { Color(last.colorHex.toColorInt()) }.getOrDefault(BrassGold)
                drawCircle(color = headColor.copy(alpha = 0.30f), radius = 9.dp.toPx(), center = Offset(lastX, lastY))
                drawCircle(color = headColor, radius = 4.2.dp.toPx(), center = Offset(lastX, lastY))
            }

            // 5. Synchronized file playback cursor
            if (playbackCursorFraction != null) {
                val cx = leftMargin + playbackCursorFraction.coerceIn(0f, 1f) * chartW
                drawLine(
                    color = Color.White.copy(alpha = 0.90f),
                    start = Offset(cx, topPad),
                    end = Offset(cx, topPad + chartH),
                    strokeWidth = 2.dp.toPx()
                )
                drawCircle(
                    color = Color.White,
                    radius = 4.dp.toPx(),
                    center = Offset(cx, topPad)
                )
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(6.dp).background(color, CircleShape))
        Spacer(modifier = Modifier.width(3.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MutedStoneText)
    }
}
