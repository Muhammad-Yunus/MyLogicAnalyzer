package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AppTab
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.SurfaceBottomBar
import com.example.ui.theme.TextSecondary

/**
 * Custom bottom navigation bar matching the exact reference mockup icons:
 * 1. Waveform pulse icon
 * 2. Decoder / sliders icon
 * 3. Trigger funnel/filter icon
 * 4. Settings gear icon
 */
@Composable
fun InstrumentBottomNavBar(
    currentTab: AppTab,
    onSelectTab: (AppTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val items = listOf(
        Triple(AppTab.WAVEFORM, stringResource(R.string.nav_waveform), "nav_waveform"),
        Triple(AppTab.DECODER, stringResource(R.string.nav_decoder), "nav_decoder"),
        Triple(AppTab.TRIGGER, stringResource(R.string.nav_trigger), "nav_trigger"),
        Triple(AppTab.SETTINGS, stringResource(R.string.nav_settings), "nav_settings"),
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(SurfaceBottomBar)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        HorizontalDivider(
            thickness = 1.dp,
            color = BorderSubtle,
            modifier = Modifier.align(Alignment.TopCenter)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { (tab, label, tag) ->
                val isSelected = currentTab == tab
                val tint by animateColorAsState(
                    targetValue = if (isSelected) CoralPrimary else TextSecondary,
                    animationSpec = spring(stiffness = 500f),
                    label = "navTint"
                )
                Box(
                    modifier = Modifier
                        .size(width = 72.dp, height = 52.dp)
                        .semantics {
                            contentDescription = label
                            selected = isSelected
                        }
                        .testTag(tag)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(bounded = false, radius = 26.dp, color = CoralPrimary),
                            role = Role.Tab,
                            onClick = { onSelectTab(tab) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.size(24.dp)) {
                        when (tab) {
                            AppTab.WAVEFORM -> drawWaveformIcon(tint)
                            AppTab.DECODER -> drawSlidersIcon(tint)
                            AppTab.TRIGGER -> drawFilterIcon(tint)
                            AppTab.SETTINGS -> drawGearIcon(tint)
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawWaveformIcon(color: Color) {
    val w = size.width
    val h = size.height
    val path = Path().apply {
        moveTo(0f, h * 0.56f)
        lineTo(w * 0.24f, h * 0.56f)
        lineTo(w * 0.36f, h * 0.16f)
        lineTo(w * 0.58f, h * 0.86f)
        lineTo(w * 0.72f, h * 0.42f)
        lineTo(w * 0.82f, h * 0.56f)
        lineTo(w, h * 0.56f)
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawSlidersIcon(color: Color) {
    val w = size.width
    val h = size.height
    val sw = 1.8.dp.toPx()
    val r = 2.7.dp.toPx()

    // Top row
    val y1 = h * 0.28f
    drawLine(color, Offset(w * 0.08f, y1), Offset(w * 0.56f, y1), sw, StrokeCap.Round)
    drawLine(color, Offset(w * 0.82f, y1), Offset(w * 0.92f, y1), sw, StrokeCap.Round)
    drawCircle(color, r, Offset(w * 0.69f, y1), style = Stroke(sw))

    // Middle row
    val y2 = h * 0.55f
    drawLine(color, Offset(w * 0.08f, y2), Offset(w * 0.20f, y2), sw, StrokeCap.Round)
    drawLine(color, Offset(w * 0.46f, y2), Offset(w * 0.92f, y2), sw, StrokeCap.Round)
    drawCircle(color, r, Offset(w * 0.33f, y2), style = Stroke(sw))

    // Bottom row
    val y3 = h * 0.82f
    drawLine(color, Offset(w * 0.08f, y3), Offset(w * 0.92f, y3), sw, StrokeCap.Round)
}

private fun DrawScope.drawFilterIcon(color: Color) {
    val w = size.width
    val h = size.height
    val path = Path().apply {
        moveTo(w * 0.12f, h * 0.16f)
        lineTo(w * 0.88f, h * 0.16f)
        lineTo(w * 0.58f, h * 0.52f)
        lineTo(w * 0.58f, h * 0.86f)
        lineTo(w * 0.42f, h * 0.78f)
        lineTo(w * 0.42f, h * 0.52f)
        close()
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = 1.8.dp.toPx(), join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawGearIcon(color: Color) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val sw = 1.7.dp.toPx()
    val outer = size.minDimension * 0.46f
    val inner = size.minDimension * 0.34f
    val path = Path()
    val teeth = 8
    for (i in 0 until teeth) {
        val baseAngle = (i * 2.0 * Math.PI / teeth)
        val a1 = baseAngle - 0.16
        val a2 = baseAngle + 0.16
        val a3 = baseAngle + (Math.PI / teeth) - 0.18
        val a4 = baseAngle + (Math.PI / teeth) + 0.18

        val p1 = Offset(cx + (outer * kotlin.math.cos(a1)).toFloat(), cy + (outer * kotlin.math.sin(a1)).toFloat())
        val p2 = Offset(cx + (outer * kotlin.math.cos(a2)).toFloat(), cy + (outer * kotlin.math.sin(a2)).toFloat())
        val p3 = Offset(cx + (inner * kotlin.math.cos(a3)).toFloat(), cy + (inner * kotlin.math.sin(a3)).toFloat())
        val p4 = Offset(cx + (inner * kotlin.math.cos(a4)).toFloat(), cy + (inner * kotlin.math.sin(a4)).toFloat())

        if (i == 0) path.moveTo(p1.x, p1.y) else path.lineTo(p1.x, p1.y)
        path.lineTo(p2.x, p2.y)
        path.lineTo(p3.x, p3.y)
        path.lineTo(p4.x, p4.y)
    }
    path.close()
    drawPath(path, color, style = Stroke(width = sw, join = StrokeJoin.Round))
    drawCircle(color, radius = size.minDimension * 0.15f, center = Offset(cx, cy), style = Stroke(sw))
}
