package pt.rasto.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

/** A midnight sky with amber runway lights: amber is for what can be tapped or is selected. */
object Hue {
    val ink = Color(0xFF080F1D)
    val panel = Color(0xFF101E32)
    val card = Color(0xFF1D2D44)
    val raised = Color(0xFF2C405B)
    val line = Color(0xFF526781)
    val text = Color(0xFFF5F9FF)
    val muted = Color(0xFFC3D2E5)
    val amber = Color(0xFFFFB570)
    val onAmber = Color(0xFF311702)
    val good = Color(0xFF7DE3B1)
    val warn = Color(0xFFFFD572)
    val bad = Color(0xFFFF9289)
    val sky = Color(0xFF96D3FF)
}

object Type {
    val hero = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
    val title =
        TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
    val body = TextStyle(fontSize = 15.sp, lineHeight = 21.sp)
    val strong = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    val small = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
    /** Codes and times in fixed width, as on a boarding pass. */
    val code =
        TextStyle(
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            letterSpacing = (-0.5).sp,
        )
    val mono =
        TextStyle(
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = FontFamily.Monospace,
        )
}

@Composable
fun RastoTheme(content: @Composable () -> Unit) =
    MaterialTheme(
        colorScheme =
            darkColorScheme(
                primary = Hue.amber,
                onPrimary = Hue.onAmber,
                primaryContainer = Hue.amber,
                onPrimaryContainer = Hue.onAmber,
                tertiary = Hue.sky,
                tertiaryContainer = Hue.raised,
                onTertiaryContainer = Hue.text,
                secondary = Hue.sky,
                background = Hue.ink,
                onBackground = Hue.text,
                surface = Hue.panel,
                onSurface = Hue.text,
                surfaceVariant = Hue.card,
                onSurfaceVariant = Hue.muted,
                surfaceContainer = Hue.card,
                surfaceContainerHigh = Hue.raised,
                surfaceContainerHighest = Hue.raised,
                secondaryContainer = Hue.raised,
                onSecondaryContainer = Hue.text,
                outline = Hue.line,
                outlineVariant = Hue.line,
                error = Hue.bad,
            )
    ) {
        Surface(color = Color.Transparent, contentColor = Hue.text, content = content)
    }

/** A ticket with two side notches at the height [notchAt]. */
class TicketShape(
    private val notchAt: Dp,
    private val radius: Dp = 24.dp,
    private val notch: Dp = 8.dp,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline =
        with(density) {
            val r = notch.toPx()
            val y = notchAt.toPx().coerceIn(r, (size.height - r).coerceAtLeast(r))
            val body =
                Path().apply {
                    addRoundRect(
                        androidx.compose.ui.geometry.RoundRect(
                            Rect(0f, 0f, size.width, size.height),
                            androidx.compose.ui.geometry.CornerRadius(radius.toPx()),
                        )
                    )
                }
            val holes =
                Path().apply {
                    addOval(Rect(-r, y - r, r, y + r))
                    addOval(Rect(size.width - r, y - r, size.width + r, y + r))
                }
            Outline.Generic(Path.combine(PathOperation.Difference, body, holes))
        }
}

private fun icon(
    name: String,
    vararg strokes: String,
    fills: List<String> = emptyList(),
): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .apply {
            strokes.forEach {
                addPath(
                    addPathNodes(it),
                    stroke = SolidColor(Color.White),
                    strokeLineWidth = 1.8f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
            fills.forEach { addPath(addPathNodes(it), fill = SolidColor(Color.White)) }
        }
        .build()

object Ico {
    val ticket =
        icon("ticket", "M4 6h16v4a2 2 0 0 0 0 4v4H4v-4a2 2 0 0 0 0-4z", "M14 9v1M14 12v1M14 15v.5")
    val compass =
        icon("compass", "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z", "M15.500 8.500l-2 5-5 2 2-5z")
    val book =
        icon(
            "book",
            "M6 4h12v16H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z",
            "M8 4v16M11.500 9h3.500M11.500 12.500h3.500",
        )
    val search =
        icon(
            "search",
            "M10.500 17a6.500 6.500 0 1 0 0-13 6.500 6.500 0 0 0 0 13z",
            "M15.500 15.500L20 20",
        )
    val plus = icon("plus", "M12 6v12M6 12h12")
    val minus = icon("minus", "M6 12h12")
    val close = icon("close", "M6 6l12 12M18 6L6 18")
    val back = icon("back", "M14 6l-6 6 6 6")
    val forward = icon("forward", "M10 6l6 6-6 6")
    val gear =
        icon(
            "sources",
            "M12 8c4.400 0 7-1.100 7-2.500S16.400 3 12 3 5 4.100 5 5.500 7.600 8 12 8z",
            "M5 5.500v13C5 19.900 7.600 21 12 21s7-1.100 7-2.500v-13",
            "M5 12c0 1.400 2.600 2.500 7 2.500s7-1.100 7-2.500",
        )
    val rain =
        icon(
            "rain",
            "M7.500 15.500a4 4 0 0 1-.3-8 5 5 0 0 1 9.600 1.200 3.400 3.400 0 0 1-.3 6.800z",
            "M9 18.500l-.7 1.500M13 18.500l-.7 1.500M17 18.500l-.7 1.500",
        )
    val moon = icon("moon", "M19.500 14.500A8 8 0 0 1 9.500 4.500a8 8 0 1 0 10 10z")
    val waves =
        icon(
            "waves",
            "M3 8c2-2 4-2 6 0s4 2 6 0 4-2 6 0",
            "M3 13c2-2 4-2 6 0s4 2 6 0 4-2 6 0",
            "M3 18c2-2 4-2 6 0s4 2 6 0 4-2 6 0",
        )
    val filter =
        icon(
            "filter",
            "M4 7h10M18 7h2M4 17h2M10 17h10",
            "M16 9a2 2 0 1 0 0-4 2 2 0 0 0 0 4z",
            "M8 19a2 2 0 1 0 0-4 2 2 0 0 0 0 4z",
        )
    val route =
        icon(
            "route",
            "M6 20a2 2 0 1 0 0-4 2 2 0 0 0 0 4z",
            "M18 8a2 2 0 1 0 0-4 2 2 0 0 0 0 4z",
            "M8 18h7a3 3 0 0 0 0-6H9a3 3 0 0 1 0-6h7",
        )
    val plane =
        icon(
            "plane",
            fills =
                listOf(
                    "M12 2c.8 0 1.400 1.200 1.400 3v4.200l7.600 4.600v2l-7.600-2.300v4.300l2.300 1.700v1.500L12 20l-3.700 1v-1.500l2.300-1.700v-4.300L3 15.800v-2l7.600-4.600V5c0-1.800.6-3 1.400-3z"
                ),
        )
    val seat = icon("seat", "M8 4v9a2 2 0 0 0 2 2h6", "M16 15v5M6 9v8a2 2 0 0 0 2 2h8", "M11 11h4")
    val clock = icon("clock", "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z", "M12 7v5l3.500 2")
    val target =
        icon(
            "target",
            "M12 19a7 7 0 1 0 0-14 7 7 0 0 0 0 14z",
            "M12 2.500v4M12 17.500v4M2.500 12h4M17.500 12h4",
        )
    val chart = icon("chart", "M4 20h16", "M7 16v-4M12 16V6M17 16V9")
    val note = icon("note", "M5 7h14M5 12h14M5 17h8")
    val trash = icon("trash", "M5 7h14M10 7V4.500h4V7M7 7l.8 13h8.400L17 7")
    val swap =
        icon(
            "swap",
            "M8 4v15M4.500 15.500L8 19l3.500-3.500",
            "M16 20V5M12.500 8.500L16 5l3.500 3.500",
        )
    val alert = icon("alert", "M12 4l9 16H3z", "M12 10v4M12 16.800v.2")
    val refresh = icon("refresh", "M19 12a7 7 0 1 1-2.200-5.100", "M19.500 3.500v4h-4")
    val calendar = icon("calendar", "M4 6h16v14H4zM4 10.500h16M8 3.500V7M16 3.500V7")
    val bell = icon("bell", "M6 17V11a6 6 0 0 1 12 0v6l1.500 1.500h-15z", "M10.500 21h3")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoundButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean? = null,
    size: Dp = 48.dp,
    grouped: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    // The icon has no words next to it: a long press shows them.
    TooltipBox(
        TooltipDefaults.rememberTooltipPositionProvider(
            // The buttons of the map stand in a column: above one is another.
            if (active != null) TooltipAnchorPosition.Start else TooltipAnchorPosition.Above
        ),
        {
            PlainTooltip(containerColor = Hue.raised, contentColor = Hue.text) {
                Text(label, style = Type.small)
            }
        },
        rememberTooltipState(),
        modifier,
    ) {
        Box(
            Modifier.size(size)
                .pressLens(interaction)
                .then(
                    when {
                        active == true -> Modifier.glass(fill = Glass.amber, rim = Glass.rim)
                        grouped -> Modifier.clip(CircleShape)
                        else ->
                            Modifier.plain(
                                CircleShape,
                                Hue.raised.copy(alpha = if (enabled) 1f else .4f),
                            )
                    }
                )
                .clickable(
                    interactionSource = interaction,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                )
                .semantics {
                    contentDescription = label
                    if (grouped && active != null) selected = active
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                null,
                Modifier.size(22.dp),
                tint =
                    when {
                        active == true -> Hue.onAmber
                        enabled -> Hue.text
                        else -> Hue.muted.copy(alpha = .5f)
                    },
            )
        }
    }
}

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    title: String? = null,
    action: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .plain(Glass.panel, Hue.card)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (title != null)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Icon(icon, null, Modifier.size(18.dp), tint = Hue.muted)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    title,
                    style = Type.strong,
                    color = Hue.text,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                action?.invoke()
            }
        content()
    }
}

/** A row of a list that opens something, tall enough for a finger. */
fun Modifier.opens(onClick: () -> Unit) =
    fillMaxWidth()
        .clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 48.dp)
        .padding(vertical = 6.dp)

/** One colour of the map and what it means. */
@Composable
fun MapKey(color: Color, text: String) =
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Spacer(Modifier.size(10.dp).background(color, CircleShape))
        Text(text, style = Type.small, color = Hue.muted)
    }

@Composable
fun Tag(text: String, color: Color, modifier: Modifier = Modifier) =
    Text(
        text,
        modifier
            .clip(CircleShape)
            .background(color.copy(alpha = .12f))
            .border(1.dp, color.copy(alpha = .24f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        style = Type.small.copy(fontWeight = FontWeight.SemiBold),
        color = color,
    )

@Composable
fun Fact(label: String, value: String, modifier: Modifier = Modifier) =
    Column(modifier) {
        Text(label, style = Type.small, color = Hue.muted)
        Text(value, style = Type.mono)
    }

/**
 * Values in columns that line up from row to row. When they do not fit side by side, there are
 * fewer columns: a value never touches the next one.
 */
@Composable
fun Facts(columns: Int, vararg facts: Pair<String, String>?) =
    Layout({ facts.filterNotNull().forEach { (label, value) -> Fact(label, value) } }) {
        cells,
        constraints ->
        val gap = 16.dp.roundToPx()
        val natural = cells.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        fun widths(n: Int) =
            List(n) { c -> natural.filterIndexed { i, _ -> i % n == c }.maxOrNull() ?: 0 }
        val room = constraints.maxWidth
        val n = (columns downTo 2).firstOrNull { widths(it).sum() + gap * (it - 1) <= room } ?: 1
        val free = (room - gap * (n - 1)).coerceAtLeast(0)
        val needed = widths(n)
        val spare = (free - needed.sum()).coerceAtLeast(0) / n
        val sizes =
            if (needed.all { it <= free / n }) List(n) { free / n }
            else needed.map { (it + spare).coerceAtMost(free) }
        val rows =
            cells
                .mapIndexed { i, cell -> cell.measure(Constraints(maxWidth = sizes[i % n])) }
                .chunked(n)
        val space = 10.dp.roundToPx()
        val height = rows.sumOf { row -> row.maxOf { it.height } } + space * (rows.size - 1)
        layout(room, height.coerceAtLeast(0)) {
            var y = 0
            rows.forEach { row ->
                var x = 0
                row.forEachIndexed { c, cell ->
                    cell.placeRelative(x, y)
                    x += sizes[c] + gap
                }
                y += row.maxOf { it.height } + space
            }
        }
    }

@Composable
fun Note(text: String, color: Color = Hue.muted) = Text(text, style = Type.small, color = color)

@Composable
fun MainButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = GlassButton(text, modifier, true, enabled, null, onClick)

@Composable
fun QuietButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) = GlassButton(text, modifier, false, true, icon, onClick)

@Composable
private fun GlassButton(
    text: String,
    modifier: Modifier,
    primary: Boolean,
    enabled: Boolean,
    icon: ImageVector?,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Button(
        onClick,
        modifier.heightIn(min = 48.dp).pressLens(interaction),
        enabled = enabled,
        interactionSource = interaction,
        shape = CircleShape,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = if (primary) Hue.amber else Hue.raised,
                contentColor = if (primary) Hue.onAmber else Hue.text,
                disabledContainerColor = Hue.ink.copy(alpha = .28f),
                disabledContentColor = Hue.muted,
            ),
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = Type.strong)
    }
}

@Composable
fun Working(text: String) =
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        Note(text)
    }
