package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.dsp.KomaSystem
import com.example.ui.theme.AnatolianRose
import com.example.ui.theme.BrassGold
import com.example.ui.theme.DimSlateText
import com.example.ui.theme.EmeraldConfirm
import com.example.ui.theme.IznikTurquoise
import com.example.ui.theme.MutedStoneText
import com.example.ui.theme.ObsidianOutlineSubtle
import com.example.ui.theme.ObsidianSurface
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun TunerGauge(
    reading: KomaSystem.KomaReading?,
    isVoiced: Boolean,
    confidence: Double,
    modifier: Modifier = Modifier
) {
    val dev = (reading?.deviationKoma ?: 0.0).coerceIn(-0.5, 0.5)
    val animatedDev by animateFloatAsState(
        targetValue = if (isVoiced && reading != null) dev.toFloat() else 0f,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessLow),
        label = "tuner_needle"
    )
    val animatedConf by animateIntAsState(
        targetValue = if (isVoiced && reading != null) (confidence * 100).toInt().coerceIn(0, 99) else 0,
        animationSpec = tween(durationMillis = 220),
        label = "tuner_conf"
    )

    val tuningColor = when {
        !isVoiced || reading == null -> DimSlateText
        abs(animatedDev) <= 0.16f -> EmeraldConfirm
        abs(animatedDev) <= 0.34f -> BrassGold
        else -> AnatolianRose
    }

    val cd = stringResource(R.string.cd_tuner_gauge)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(ObsidianSurface, RoundedCornerShape(20.dp))
            .border(1.dp, ObsidianOutlineSubtle, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .semantics { contentDescription = cd },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = reading?.perdeName ?: "—",
                    style = MaterialTheme.typography.headlineLarge,
                    color = if (isVoiced) MaterialTheme.colorScheme.onSurface else MutedStoneText
                )
                Text(
                    text = if (reading != null) {
                        "${reading.relativeToTonic} · ${reading.westernNote}"
                    } else {
                        "Perde bekleniyor"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedStoneText
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = if (reading != null) KomaSystem.formatDeviation(animatedDev.toDouble()) else "0.0 k",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = MaterialTheme.typography.labelMedium.fontFamily,
                        fontWeight = FontWeight.Bold
                    ),
                    color = tuningColor
                )
                Text(
                    text = if (reading != null) {
                        String.format(Locale.US, "%.1f Hz · %d%%", reading.freqHz, animatedConf)
                    } else {
                        "— Hz"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = DimSlateText
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp)
            ) {
                val centerX = size.width / 2f
                val bottomY = size.height - 6.dp.toPx()
                val radius = minOf(size.width * 0.44f, size.height * 0.90f)

                // Draw semicircle track
                drawArc(
                    brush = Brush.horizontalGradient(
                        listOf(
                            AnatolianRose.copy(alpha = 0.35f),
                            BrassGold.copy(alpha = 0.35f),
                            EmeraldConfirm.copy(alpha = 0.55f),
                            BrassGold.copy(alpha = 0.35f),
                            AnatolianRose.copy(alpha = 0.35f)
                        )
                    ),
                    startAngle = 195f,
                    sweepAngle = 150f,
                    useCenter = false,
                    topLeft = Offset(centerX - radius, bottomY - radius),
                    size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                )

                // Draw tick marks (-0.5 .. +0.5 koma)
                val tickCount = 10
                for (i in 0..tickCount) {
                    val norm = (i.toFloat() / tickCount) * 2f - 1f // -1..1
                    val angleDeg = 270f + norm * 75f
                    val angleRad = angleDeg * (PI / 180.0)
                    val isCenter = i == tickCount / 2
                    val isMajor = i % 2 == 0
                    val innerR = radius - (if (isCenter) 14.dp.toPx() else if (isMajor) 9.dp.toPx() else 5.dp.toPx())
                    val outerR = radius + if (isCenter) 3.dp.toPx() else 0f
                    val x1 = centerX + (cos(angleRad) * innerR).toFloat()
                    val y1 = bottomY + (sin(angleRad) * innerR).toFloat()
                    val x2 = centerX + (cos(angleRad) * outerR).toFloat()
                    val y2 = bottomY + (sin(angleRad) * outerR).toFloat()

                    drawLine(
                        color = if (isCenter) EmeraldConfirm else MutedStoneText.copy(alpha = if (isMajor) 0.7f else 0.35f),
                        start = Offset(x1, y1),
                        end = Offset(x2, y2),
                        strokeWidth = if (isCenter) 2.5.dp.toPx() else 1.2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // Draw active needle
                val needleNorm = (animatedDev / 0.5f).coerceIn(-1f, 1f)
                val needleAngleRad = (270f + needleNorm * 75f) * (PI / 180.0)
                val needleLen = radius - 6.dp.toPx()
                val tipX = centerX + (cos(needleAngleRad) * needleLen).toFloat()
                val tipY = bottomY + (sin(needleAngleRad) * needleLen).toFloat()

                // Soft glow line
                drawLine(
                    color = tuningColor.copy(alpha = if (isVoiced) 0.30f else 0.08f),
                    start = Offset(centerX, bottomY),
                    end = Offset(tipX, tipY),
                    strokeWidth = 7.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = tuningColor,
                    start = Offset(centerX, bottomY),
                    end = Offset(tipX, tipY),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawCircle(
                    color = tuningColor,
                    radius = 5.dp.toPx(),
                    center = Offset(centerX, bottomY)
                )
                drawCircle(
                    color = Color(0xFF0D0E12),
                    radius = 2.dp.toPx(),
                    center = Offset(centerX, bottomY)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("-0.5 k (pes)", style = MaterialTheme.typography.labelSmall, color = DimSlateText)
            Text("0.0 k", style = MaterialTheme.typography.labelSmall, color = EmeraldConfirm.copy(alpha = 0.85f))
            Text("+0.5 k (tiz)", style = MaterialTheme.typography.labelSmall, color = DimSlateText)
        }
    }
}
