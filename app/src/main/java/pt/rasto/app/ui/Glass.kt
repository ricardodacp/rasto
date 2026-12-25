package pt.rasto.app.ui

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * Glass is for what floats over the map: the panel, the bar and the map's buttons. Inside the panel
 * only the tickets stand out; cards, fields and buttons are plain.
 */
internal object Glass {
    val sheet = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)
    val panel = RoundedCornerShape(24.dp)
    val field = RoundedCornerShape(18.dp)

    val clear =
        Brush.verticalGradient(
            0f to Color(0x37FFFFFF),
            .45f to Color(0x15DBEAFF),
            1f to Color(0x20B7D6FF),
        )
    val lens =
        Brush.verticalGradient(
            0f to Color(0x55FFFFFF),
            .36f to Color(0x21CDEAFF),
            .78f to Color(0x1397CBFF),
            1f to Color(0x31B9E6FF),
        )
    val ticket =
        Brush.linearGradient(listOf(Color(0x42488DD3), Color(0x195F9FDA), Color(0x28FFD0A0)))
    val amber = Brush.verticalGradient(listOf(Color(0xFFFFD6A0), Hue.amber, Color(0xFFFF994D)))
    val rim =
        Brush.linearGradient(
            0f to Color(0xA6FFFFFF),
            .28f to Color(0x38F2FAFF),
            .65f to Color(0x17D8E9FF),
            1f to Color(0x66D5E6FF),
        )
    val edge = Brush.linearGradient(listOf(Color(0x50FFFFFF), Color(0x0FFFFFFF), Color(0x27BFD8FF)))
}

internal fun Modifier.glass(
    shape: Shape = CircleShape,
    fill: Brush = Glass.clear,
    rim: Brush = Glass.edge,
) = clip(shape).background(fill).border(1.dp, rim, shape)

internal fun Modifier.plain(shape: Shape, color: Color) = clip(shape).background(color)

/** The look of a text field, also for what opens a list, a calendar or a clock. */
internal fun Modifier.field() =
    plain(Glass.field, Hue.ink.copy(alpha = .20f))
        .border(1.dp, Hue.muted.copy(alpha = .38f), Glass.field)

@Composable
internal fun Modifier.pressLens(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by
        animateFloatAsState(
            if (pressed) .94f else 1f,
            spring(dampingRatio = .65f, stiffness = Spring.StiffnessMedium),
            label = "Glass press",
        )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

// The map is the shared full-screen source for the sheet and controls.
// Reuse their display lists, never read pixels back from the GPU.
internal val supportsGlassBlur
    @Composable
    get() =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocalView.current.isHardwareAccelerated

@Composable
internal fun rememberBackdrop(): GraphicsLayer? =
    if (supportsGlassBlur) rememberGraphicsLayer() else null

private const val SAMPLE = 4

/**
 * All map controls share one low-resolution frosted image instead of blurring a full-screen texture
 * again at every step of a drag.
 */
@Composable
internal fun Modifier.backdrop(frost: GraphicsLayer?): Modifier {
    if (frost == null) return this
    val original = rememberGraphicsLayer()
    val radius = with(LocalDensity.current) { 16.dp.toPx() / SAMPLE }
    val effect = remember(radius) { BlurEffect(radius, radius, TileMode.Clamp) }
    return drawWithContent {
        original.record { this@drawWithContent.drawContent() }
        drawLayer(original)
        frost.renderEffect = effect
        val w = (size.width.toInt() + SAMPLE - 1) / SAMPLE
        val h = (size.height.toInt() + SAMPLE - 1) / SAMPLE
        frost.record(size = IntSize(w, h)) {
            scale(1f / SAMPLE, pivot = Offset.Zero) { drawLayer(original) }
        }
    }
}

/**
 * Sample the blurred backdrop under the glass. Text, icons and the rim stay sharp. Taps stop here,
 * so that a gap between controls does not reach the map behind.
 */
@Composable
internal fun GlassSurface(
    source: GraphicsLayer?,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    sheet: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val tint =
        remember(sheet, source) {
            val opacity = if (source == null) .95f else if (sheet) .70f else .62f
            if (sheet)
                Brush.verticalGradient(
                    0f to Color(0xFF1E334F).copy(alpha = opacity),
                    .28f to Hue.panel.copy(alpha = opacity + .04f),
                    1f to Hue.ink.copy(alpha = .98f),
                )
            else
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF304158).copy(alpha = opacity),
                        Hue.panel.copy(alpha = opacity + .04f),
                    )
                )
        }
    Box(
        modifier
            .shadow(12.dp, shape, clip = false)
            .clip(shape)
            .border(1.dp, Glass.rim, shape)
            .pointerInput(Unit) {}
    ) {
        if (source != null) {
            var origin by remember { mutableStateOf(Offset.Zero) }
            Spacer(
                Modifier.matchParentSize()
                    .onGloballyPositioned { origin = it.positionInRoot() }
                    .drawBehind {
                        scale(if (sheet) 1.02f else 1.08f) {
                            translate(-origin.x, -origin.y) {
                                scale(SAMPLE.toFloat(), pivot = Offset.Zero) { drawLayer(source) }
                            }
                        }
                    }
            )
        }
        Spacer(
            Modifier.matchParentSize().background(tint).drawWithCache {
                // Reflected sky at the top edge fades out before the body of the sheet.
                val light =
                    Brush.radialGradient(
                        listOf(Color(0x3894E8FF), Color.Transparent),
                        center = Offset(size.width * .14f, 0f),
                        radius =
                            if (sheet) 220.dp.toPx()
                            else (size.minDimension * 1.5f).coerceAtMost(220.dp.toPx()),
                    )
                val reflection =
                    Brush.verticalGradient(
                        listOf(Color(0x27FFFFFF), Color.Transparent),
                        endY = 8.dp.toPx(),
                    )
                onDrawBehind {
                    drawRect(
                        light,
                        size = size.copy(height = size.height.coerceAtMost(220.dp.toPx())),
                    )
                    drawRect(reflection, size = size.copy(height = 8.dp.toPx()))
                }
            }
        )
        content()
    }
}
