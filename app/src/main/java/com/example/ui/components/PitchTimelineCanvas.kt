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
import androidx.compose.ui.graphics.Brush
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
import kotlin.math.ceil
import kotlin.math.floor

private data class GuideAnchor(val komaOffset: Int, val baseLabel: String)

private val OCTAVE_GUIDE_ANCHORS = listOf(
    GuideAnchor(0, "Rast"),
    GuideAnchor(9, "Düg"),
    GuideAnchor(17, "Seg"),
    GuideAnchor(22, "Çarg"),
    GuideAnchor(31, "Nevâ"),
    GuideAnchor(40, "Hüs"),
    GuideAnchor(44, "Acem")
)

private fun guideLabelFor(offset: Int, octave: Int): String = when {
    octave >= 1 && offset == 0 -> "Gerd"
    octave >= 1 && offset == 9 -> "Muh"
    octave <= -1 && offset == 31 -> "Yegâh"
    octave <= -1 && offset == 40 -> "HüsAş"
    octave <= -1 && offset == 44 -> "AcAş"
    octave == 0 -> OCTAVE_GUIDE_ANCHORS.firstOrNull { it.komaOffset == offset }?.baseLabel ?: ""
    octave > 0 -> "Tîz"
    else -> "Kaba"
}

/**
 * Unwraps the pitch series into a continuous melody line without modulo-53 seam teleports,
 * applies multi-pass Gaussian smoothing per breath segment, and auto-frames the vertical
 * octave window with collision-free Arel-Ezgi-Uzdilek perde labels.
 */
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
                    text = if (points.isEmpty()) "Kesintisiz seyir eğrisi" else "${points.size} örnek",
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
            val leftMargin = 40.dp.toPx()
            val chartW = (size.width - leftMargin - 8.dp.toPx()).coerceAtLeast(10f)
            val topPad = 10.dp.toPx()
            val bottomPad = 10.dp.toPx()
            val chartH = (size.height - topPad - bottomPad).coerceAtLeast(10f)

            // Build truly unwrapped continuous pitch array so crossing Rast (0) or Gerdâniye (53)
            // never teleports the curve vertically across the chart.
            val n = points.size
            val unwrapped = DoubleArray(n)
            if (n > 0) {
                unwrapped[0] = points[0].continuousKoma
                for (i in 1 until n) {
                    val prev = unwrapped[i - 1]
                    var cur = points[i].continuousKoma
                    // Keep octave continuity against any rare residual octave slip
                    while (cur - prev > 32.0) cur -= KomaSystem.KOMAS_PER_OCTAVE
                    while (prev - cur > 32.0) cur += KomaSystem.KOMAS_PER_OCTAVE
                    unwrapped[i] = cur
                }
            }

            // Dynamic auto-framed vertical window (minimum 28-koma span so subtle hums stay calm)
            val minKoma: Double
            val maxKoma: Double
            if (n == 0) {
                minKoma = -4.0
                maxKoma = 56.0
            } else {
                val sorted = unwrapped.sorted()
                val loP = sorted[(n * 0.02).toInt().coerceIn(0, n - 1)]
                val hiP = sorted[(n * 0.98).toInt().coerceIn(0, n - 1)]
                val pad = 5.0
                val rawMin = loP - pad
                val rawMax = hiP + pad
                val span = rawMax - rawMin
                val minSpan = 28.0
                if (span < minSpan) {
                    val mid = (rawMin + rawMax) * 0.5
                    minKoma = mid - minSpan * 0.5
                    maxKoma = mid + minSpan * 0.5
                } else {
                    minKoma = rawMin
                    maxKoma = rawMax
                }
            }
            val komaRange = (maxKoma - minKoma).coerceAtLeast(1.0)

            fun yForKoma(k: Double): Float {
                val norm = ((k - minKoma) / komaRange).coerceIn(0.0, 1.0)
                return topPad + chartH * (1f - norm.toFloat())
            }

            // 1. Translucent makam region bands
            if (n >= 2) {
                var bandStart = 0
                while (bandStart < n) {
                    val colorHex = points[bandStart].colorHex
                    var bandEnd = bandStart + 1
                    while (bandEnd < n && points[bandEnd].colorHex == colorHex) {
                        bandEnd++
                    }
                    val x0 = leftMargin + (bandStart.toFloat() / (n - 1).coerceAtLeast(1)) * chartW
                    val x1 = leftMargin + ((bandEnd - 1).coerceAtLeast(bandStart).toFloat() / (n - 1).coerceAtLeast(1)) * chartW
                    val bandColor = runCatching { Color(colorHex.toColorInt()) }.getOrDefault(BrassGold)
                    drawRect(
                        color = bandColor.copy(alpha = 0.11f),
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

            // 2. Horizontal perde grid lines for every octave in view, with label collision skipping
            val minOct = floor(minKoma / KomaSystem.KOMAS_PER_OCTAVE).toInt()
            val maxOct = ceil(maxKoma / KomaSystem.KOMAS_PER_OCTAVE).toInt()
            val minLabelGapPx = 14.dp.toPx()
            val drawnLabelYs = mutableListOf<Float>()

            for (oct in minOct..maxOct) {
                for (anchor in OCTAVE_GUIDE_ANCHORS) {
                    val kVal = (oct * KomaSystem.KOMAS_PER_OCTAVE + anchor.komaOffset).toDouble()
                    if (kVal < minKoma || kVal > maxKoma) continue
                    val y = yForKoma(kVal)
                    drawLine(
                        color = ObsidianOutlineSubtle.copy(alpha = 0.75f),
                        start = Offset(leftMargin, y),
                        end = Offset(size.width - 4.dp.toPx(), y),
                        strokeWidth = 0.7.dp.toPx()
                    )
                    if (drawnLabelYs.none { abs(it - y) < minLabelGapPx }) {
                        val lbl = guideLabelFor(anchor.komaOffset, oct)
                        if (lbl.isNotEmpty()) {
                            drawnLabelYs.add(y)
                            drawText(
                                textMeasurer = textMeasurer,
                                text = lbl,
                                topLeft = Offset(2.dp.toPx(), (y - 6.dp.toPx()).coerceIn(0f, size.height - 12.dp.toPx())),
                                style = labelStyle
                            )
                        }
                    }
                }
            }

            // 3. Active Makam Guide Overlay (Karar, Güçlü, Ayırt edici) across visible octaves
            if (activeMakam != null) {
                for (oct in minOct..maxOct) {
                    val base = oct * KomaSystem.KOMAS_PER_OCTAVE
                    val kararK = (base + KomaSystem.wrapKomaInt(activeTonicKoma)).toDouble()
                    if (kararK in minKoma..maxKoma) {
                        val y = yForKoma(kararK)
                        drawLine(
                            color = BrassGold.copy(alpha = 0.75f),
                            start = Offset(leftMargin, y),
                            end = Offset(size.width - 4.dp.toPx(), y),
                            strokeWidth = 1.6.dp.toPx(),
                            pathEffect = dashedEffect
                        )
                    }
                    val gucluK = (base + KomaSystem.wrapKomaInt(activeTonicKoma + activeMakam.guclu)).toDouble()
                    if (gucluK in minKoma..maxKoma) {
                        val y = yForKoma(gucluK)
                        drawLine(
                            color = IznikTurquoise.copy(alpha = 0.75f),
                            start = Offset(leftMargin, y),
                            end = Offset(size.width - 4.dp.toPx(), y),
                            strokeWidth = 1.4.dp.toPx(),
                            pathEffect = dashedEffect
                        )
                    }
                    for (d in activeMakam.ayirtedici) {
                        val dK = (base + KomaSystem.wrapKomaInt(activeTonicKoma + d)).toDouble()
                        if (dK in minKoma..maxKoma) {
                            val y = yForKoma(dK)
                            drawLine(
                                color = AnatolianRose.copy(alpha = 0.62f),
                                start = Offset(leftMargin, y),
                                end = Offset(size.width - 4.dp.toPx(), y),
                                strokeWidth = 1.2.dp.toPx(),
                                pathEffect = dashedEffect
                            )
                        }
                    }
                }
            }

            // 4. Multi-pass Gaussian smoothed continuous pitch trace (breaks only at real breath gaps)
            if (n == 0) {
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
                val xs = FloatArray(n) { i ->
                    leftMargin + (if (n > 1) i.toFloat() / (n - 1) else 1f) * chartW
                }

                // Split strictly on genuine silence/breath gaps (> 1100 ms), NEVER on pitch jumps
                val linePath = Path()
                val fillPath = Path()
                var segStart = 0
                var lastDrawnX = xs[n - 1]
                var lastDrawnY = yForKoma(unwrapped[n - 1])

                while (segStart < n) {
                    var segEnd = segStart
                    while (segEnd + 1 < n) {
                        val gapMs = points[segEnd + 1].timeMs - points[segEnd].timeMs
                        if (gapMs > 1100L) break
                        segEnd++
                    }

                    val segLen = segEnd - segStart + 1
                    if (segLen >= 2) {
                        // Copy segment and run 3-pass Gaussian smoothing [1, 4, 6, 4, 1] / 16
                        val buf = DoubleArray(segLen) { unwrapped[segStart + it] }
                        val tmp = DoubleArray(segLen)
                        repeat(3) {
                            for (i in 0 until segLen) {
                                val v0 = buf[(i - 2).coerceAtLeast(0)]
                                val v1 = buf[(i - 1).coerceAtLeast(0)]
                                val v2 = buf[i]
                                val v3 = buf[(i + 1).coerceAtMost(segLen - 1)]
                                val v4 = buf[(i + 2).coerceAtMost(segLen - 1)]
                                tmp[i] = (v0 + v1 * 4.0 + v2 * 6.0 + v3 * 4.0 + v4) / 16.0
                            }
                            System.arraycopy(tmp, 0, buf, 0, segLen)
                        }

                        val ys = FloatArray(segLen) { yForKoma(buf[it]) }
                        val sx0 = xs[segStart]
                        val sy0 = ys[0]

                        linePath.moveTo(sx0, sy0)
                        fillPath.moveTo(sx0, topPad + chartH)
                        fillPath.lineTo(sx0, sy0)

                        if (segLen == 2) {
                            linePath.lineTo(xs[segEnd], ys[1])
                            fillPath.lineTo(xs[segEnd], ys[1])
                        } else {
                            for (k in 0 until segLen - 1) {
                                val i0 = (k - 1).coerceAtLeast(0)
                                val i1 = k
                                val i2 = k + 1
                                val i3 = (k + 2).coerceAtMost(segLen - 1)
                                val tension = 0.18f
                                val x0 = xs[segStart + i0]
                                val x1 = xs[segStart + i1]
                                val x2 = xs[segStart + i2]
                                val x3 = xs[segStart + i3]
                                val cp1x = x1 + (x2 - x0) * tension
                                val cp1y = (ys[i1] + (ys[i2] - ys[i0]) * tension).coerceIn(topPad, topPad + chartH)
                                val cp2x = x2 - (x3 - x1) * tension
                                val cp2y = (ys[i2] - (ys[i3] - ys[i1]) * tension).coerceIn(topPad, topPad + chartH)
                                linePath.cubicTo(cp1x, cp1y, cp2x, cp2y, x2, ys[i2])
                                fillPath.cubicTo(cp1x, cp1y, cp2x, cp2y, x2, ys[i2])
                            }
                        }
                        fillPath.lineTo(xs[segEnd], topPad + chartH)
                        fillPath.close()
                        lastDrawnX = xs[segEnd]
                        lastDrawnY = ys[segLen - 1]
                    }

                    segStart = segEnd + 1
                }

                // Soft translucent acoustic glow under the continuous melody curve
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(BrassGold.copy(alpha = 0.18f), Color.Transparent),
                        startY = topPad,
                        endY = topPad + chartH
                    )
                )
                drawPath(
                    path = linePath,
                    color = BrassGold.copy(alpha = 0.24f),
                    style = Stroke(width = 6.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    path = linePath,
                    color = BrassGold,
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                val last = points.last()
                val headColor = runCatching { Color(last.colorHex.toColorInt()) }.getOrDefault(BrassGold)
                drawCircle(color = headColor.copy(alpha = 0.28f), radius = 10.dp.toPx(), center = Offset(lastDrawnX, lastDrawnY))
                drawCircle(color = headColor, radius = 4.4.dp.toPx(), center = Offset(lastDrawnX, lastDrawnY))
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
