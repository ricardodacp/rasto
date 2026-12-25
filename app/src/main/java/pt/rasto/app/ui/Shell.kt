package pt.rasto.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import pt.rasto.app.R
import pt.rasto.app.Strings

@Composable
fun Shell(m: AppModel) {
    val saved by m.store.data.collectAsStateWithLifecycle()
    val hubs =
        remember(m.ready) { if (m.ready) m.dir.airports.filter { it.size == 3 } else emptyList() }

    val scene = run {
        val p = m.page
        fun line(f: pt.rasto.app.data.SavedFlight, strong: Boolean) =
            m.dir.airport(f.from)?.let { a -> m.dir.airport(f.to)?.let { b -> Line(a, b, strong) } }
        val lines =
            remember(p, saved.flights, m.form, m.selectedRoute, m.ready) {
                if (!m.ready) emptyList()
                else
                    when (p) {
                        is Page.Flight ->
                            saved.flights.filter { it.id == p.id }.mapNotNull { line(it, true) }
                        Page.Trips ->
                            saved.flights
                                .filter { !it.isPast(Instant.now()) }
                                .mapNotNull { line(it, false) }
                        Page.Logbook ->
                            saved.flights
                                .filter { it.isPast(Instant.now()) }
                                .mapNotNull { line(it, false) }
                        Page.Search ->
                            m.form.from
                                ?.let { a ->
                                    m.form.to?.let { b ->
                                        a.airports.take(3).flatMap { x ->
                                            b.airports.take(3).map { Line(x, it, false) }
                                        }
                                    }
                                }
                                .orEmpty()
                        is Page.Aircraft ->
                            m.selectedRoute.value
                                ?.let { r ->
                                    if (r.from != null && r.to != null)
                                        listOf(Line(r.from, r.to, false))
                                    else null
                                }
                                .orEmpty()
                        else -> emptyList()
                    }
            }
        val selectedHex = m.selected?.hex
        val planes =
            remember(m.traffic, saved.filter, m.selected) {
                val received =
                    m.traffic?.aircraft.orEmpty().filter {
                        saved.filter.accepts(it) || it.hex == selectedHex
                    }
                // The open aircraft has its own updates, which go on when the map's fail.
                val apart = m.selected?.takeIf { s -> received.none { it.hex == s.hex } }
                received + listOfNotNull(apart)
            }
        val dots =
            remember(p, m.statuses) {
                if (p == Page.Explore)
                    m.statuses.value.orEmpty().map { Dot(it.airport, it.severity) }
                else emptyList()
            }
        Scene(
            planes,
            m.traffic?.wide == false,
            m.traffic != null && m.trafficError != null,
            selectedHex,
            m.trail,
            lines,
            dots,
            m.radar,
            m.sigmets,
            m.night,
        )
    }

    ShellFrame(m, saved.filter.active) { covered ->
        MapLayer(
            scene,
            m.aim,
            saved.map,
            covered,
            hubs,
            m.liveries,
            Modifier.fillMaxSize(),
            m::moved,
            { h -> m.traffic?.aircraft?.firstOrNull { it.hex == h }?.let(m::select) },
            { c -> m.dir.airport(c)?.let(m::openAirport) },
            { m.notice = Notice(Strings[R.string.map_offline]) },
        )
    }
}

private val dockMargin = 10.dp
private val railWidth = 84.dp
private val tabs = listOf(Page.Trips, Page.Explore, Page.Logbook, Page.Search)

/** A hidden panel keeps its page, which must not answer the Back button. */
internal val LocalPanelShown = compositionLocalOf { true }

/**
 * The app's frame: the map behind, a sliding sheet with three heights and the navigation bar. On a
 * wide window, the bar stands at the side and the sheet next to it, open or hidden.
 */
@Composable
fun ShellFrame(
    m: AppModel,
    filtered: Boolean,
    startExpanded: Boolean = false,
    map: @Composable (Covered) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().background(Hue.ink)) {
        val h = constraints.maxHeight.toFloat()
        val top =
            with(density) { (WindowInsets.statusBars.getTop(this) + 12.dp.toPx()).coerceAtMost(h) }
        val nav = WindowInsets.navigationBars.getBottom(density)
        val ime = WindowInsets.ime.getBottom(density)
        val side = maxWidth >= 840.dp || (maxWidth >= 600.dp && maxWidth > maxHeight)
        val sheetWidth = if (side) (maxWidth * .45f).coerceIn(300.dp, 400.dp) else 640.dp
        // The camera's cutout and the system's buttons take the sides of a phone held sideways.
        val edges = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
        // The icon and the margins take 48 dp. The label grows with the text size.
        val dockHeight = maxOf(70.dp, 48.dp + with(density) { 14.sp.toDp() })
        val reserved =
            with(density) { (if (side) dockMargin else dockHeight + dockMargin + 8.dp).roundToPx() }
        val bottom = (h - maxOf(nav, ime) - reserved).coerceAtLeast(top)
        val minPanelHeight = with(density) { 240.dp.toPx() }
        // Keep the map camera steady while the keyboard changes the available panel height.
        val mapMiddle =
            if (side) top
            else minOf((h - nav) * .45f, h - nav - reserved - minPanelHeight).coerceAtLeast(top)
        val middle = minOf(mapMiddle, bottom - minPanelHeight).coerceAtLeast(top)
        val stops = SheetStops(top, middle, bottom)
        val sheet = remember {
            SheetMotion(scope, stops, if (startExpanded) SheetLevel.Expanded else SheetLevel.Middle)
        }
        SideEffect { sheet.resize(stops) }
        val threshold = with(density) { 500.dp.toPx() }
        val closed = sheet.level == SheetLevel.Hidden
        val hidden by remember(sheet, bottom) { derivedStateOf { sheet.y >= bottom } }
        var taps by remember { mutableIntStateOf(0) }
        val focus = LocalFocusManager.current
        LaunchedEffect(closed) { if (closed) focus.clearFocus(force = true) }
        LaunchedEffect(m.page, m.panelRequest) {
            if (m.page == Page.Search) sheet.move(SheetLevel.Expanded)
            else if (sheet.level == SheetLevel.Hidden) sheet.move(SheetLevel.Middle)
        }
        BackHandler(!closed) {
            if (m.stack.size > 1) m.back() else sheet.move(SheetLevel.Hidden)
        }

        // What the bar and the open panel take from the start of a wide window.
        val startSpace =
            when {
                !side -> 0.dp
                closed -> dockMargin + railWidth
                else -> dockMargin + railWidth + sheetWidth
            }
        val mapLayer = rememberBackdrop()
        var noticeEnd by remember { mutableIntStateOf(0) }
        Box(Modifier.fillMaxSize().backdrop(mapLayer)) {
            val direction = LocalLayoutDirection.current
            val start = with(density) { startSpace.roundToPx() }
            map(
                Covered(
                    edges.getLeft(density, direction) +
                        if (direction == LayoutDirection.Ltr) start else 0,
                    edges.getRight(density, direction) +
                        if (direction == LayoutDirection.Rtl) start else 0,
                    if (closed || side) nav + reserved else (h - mapMiddle).roundToInt(),
                    noticeEnd,
                )
            )
        }

        GlassSurface(
            mapLayer,
            Modifier.align(Alignment.TopEnd)
                .windowInsetsPadding(edges)
                .statusBarsPadding()
                .padding(12.dp),
        ) {
            RoundButton(Ico.gear, Strings[R.string.data_sources], grouped = true, size = 54.dp) {
                m.open(Page.Sources)
            }
        }
        // Under the open panel nobody sees it, but a screen reader would still announce it.
        val covered by remember(sheet, top) { derivedStateOf { sheet.y <= top } }
        if (side || !covered)
            TrafficNotice(
                m,
                mapLayer,
                // Between the map's credits and the button of the data sources.
                Modifier.align(Alignment.TopStart)
                    .windowInsetsPadding(edges)
                    .systemBarsPadding()
                    .padding(top = 12.dp, start = startSpace + 52.dp, end = 78.dp, bottom = 12.dp),
            ) {
                noticeEnd = it
            }
        val showTools by
            remember(middle, top, density) {
                val limit = with(density) { maxOf(top + 272.dp.toPx(), middle - 16.dp.toPx()) }
                derivedStateOf { sheet.y > limit }
            }
        if (side || showTools) {
            GlassSurface(
                mapLayer,
                Modifier.align(Alignment.TopEnd).windowInsetsPadding(edges).offset {
                    val y =
                        if (side) top + 62.dp.toPx()
                        else (sheet.y - 216.dp.toPx()).coerceAtLeast(top + 56.dp.toPx())
                    IntOffset(
                        -12.dp.roundToPx(),
                        y.roundToInt(),
                    )
                },
            ) {
                Column(Modifier.padding(3.dp)) {
                    RoundButton(
                        Ico.filter,
                        Strings[R.string.radar_filters],
                        active = filtered,
                        grouped = true,
                    ) {
                        m.open(Page.Filters)
                    }
                    RoundButton(
                        Ico.rain,
                        Strings[R.string.rain_radar],
                        active = m.radar != null,
                        grouped = true,
                    ) {
                        m.toggleRadar()
                    }
                    RoundButton(
                        Ico.waves,
                        Strings[R.string.turbulence_warnings],
                        active = m.sigmets.isNotEmpty(),
                        grouped = true,
                    ) {
                        m.toggleSigmets()
                    }
                    RoundButton(
                        Ico.moon,
                        Strings[R.string.show_night],
                        active = m.night,
                        grouped = true,
                    ) {
                        m.night = !m.night
                    }
                }
            }
        }

        val dragState = rememberDraggableState { sheet.drag(it) }
        val nested =
            remember(sheet, stops, threshold) {
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource) =
                        if (available.y < 0 && source == NestedScrollSource.UserInput)
                            Offset(0f, sheet.drag(available.y))
                        else Offset.Zero

                    override fun onPostScroll(
                        consumed: Offset,
                        available: Offset,
                        source: NestedScrollSource,
                    ) =
                        if (available.y > 0 && source == NestedScrollSource.UserInput)
                            Offset(0f, sheet.drag(available.y))
                        else Offset.Zero

                    override suspend fun onPreFling(available: Velocity): Velocity {
                        if (sheet.y == top) {
                            sheet.move(SheetLevel.Expanded)
                            return Velocity.Zero
                        }
                        if (sheet.y == middle && sheet.level == SheetLevel.Middle)
                            return Velocity.Zero
                        sheet.settle(available.y, threshold)
                        return Velocity(0f, available.y)
                    }
                }
            }
        // Keep the page in composition for drafts and scroll position, but skip placement,
        // hit testing and drawing once it is entirely off screen.
        Box(
            Modifier.align(if (side) Alignment.TopStart else Alignment.TopCenter)
                .windowInsetsPadding(edges)
                .padding(start = if (side) dockMargin + railWidth else 0.dp)
                .widthIn(max = sheetWidth)
                .fillMaxWidth()
                .height(with(density) { bottom.toDp() })
                .padding(horizontal = 6.dp)
                .clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
                .layout { measurable, constraints ->
                    val page = measurable.measure(constraints.copy(minHeight = 0))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        if (!hidden) page.placeWithLayer(0, sheet.y.roundToInt())
                    }
                }
        ) {
            GlassSurface(
                mapLayer,
                Modifier.fillMaxWidth()
                    .height(with(density) { (bottom - top).toDp() })
                    .nestedScroll(nested),
                shape = Glass.sheet,
                sheet = true,
            ) {
                Column {
                    Box(
                        Modifier.fillMaxWidth()
                            .draggable(
                                dragState,
                                Orientation.Vertical,
                                onDragStopped = { sheet.settle(it, threshold) },
                            )
                            .clickable(role = Role.Button) { sheet.move(SheetLevel.Hidden) }
                            .semantics { contentDescription = Strings[R.string.hide_panel] }
                            .height(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Spacer(
                            Modifier.size(54.dp, 4.dp)
                                .background(Hue.muted.copy(alpha = .55f), CircleShape)
                        )
                    }
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        CompositionLocalProvider(
                            LocalPanelShown provides !closed,
                            LocalTabTaps provides taps,
                        ) {
                            PageBody(m)
                        }
                    }
                    if (sheet.level != SheetLevel.Expanded)
                        Spacer(Modifier.height(with(density) { (middle - top).toDp() }))
                }
            }
        }

        val current = m.stack.last { it in tabs }
        val select: (Page) -> Unit = { target ->
            when {
                target != m.page -> m.tab(target)
                !closed -> taps++
                target == Page.Search -> sheet.move(SheetLevel.Expanded)
                else -> sheet.move(SheetLevel.Middle)
            }
        }
        if (side)
            Dock(
                current,
                mapLayer,
                true,
                Modifier.align(Alignment.CenterStart)
                    .windowInsetsPadding(edges)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(start = dockMargin)
                    .width(railWidth)
                    .height(dockHeight * tabs.size),
                select,
            )
        else
            Dock(
                current,
                mapLayer,
                false,
                Modifier.align(Alignment.BottomCenter)
                    .windowInsetsPadding(edges)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = dockMargin)
                    .widthIn(max = 540.dp)
                    .fillMaxWidth()
                    .height(dockHeight)
                    .draggable(
                        dragState,
                        Orientation.Vertical,
                        enabled = closed,
                        onDragStopped = { sheet.settle(it, threshold) },
                    ),
                select,
            )
        if (closed && side)
            GlassSurface(
                mapLayer,
                Modifier.align(Alignment.CenterStart)
                    .windowInsetsPadding(edges)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(start = startSpace + 8.dp),
            ) {
                RoundButton(Ico.forward, Strings[R.string.show_panel], grouped = true) {
                    sheet.move(SheetLevel.Middle)
                }
            }
        else if (closed)
            // The handle is drawn on the bar, but a finger also finds it just above.
            Box(
                Modifier.align(Alignment.BottomCenter)
                    .windowInsetsPadding(edges)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(bottom = dockMargin + dockHeight - 14.dp)
                    .size(96.dp, 48.dp)
                    .clickable(
                        remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                    ) {
                        sheet.move(SheetLevel.Middle)
                    }
                    .semantics { contentDescription = Strings[R.string.show_panel] }
                    .padding(bottom = 6.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Spacer(
                    Modifier.size(46.dp, 3.dp).background(Hue.muted.copy(alpha = .5f), CircleShape)
                )
            }
        NoticeBar(
            m,
            Modifier.align(Alignment.BottomCenter)
                .windowInsetsPadding(edges)
                .navigationBarsPadding()
                .imePadding()
                .padding(start = startSpace)
                .padding(horizontal = 16.dp)
                .padding(bottom = if (side) 16.dp else dockHeight + dockMargin + 14.dp),
        )
    }
}

/** A message just above the bar, where it hides no title, for long enough to act on it. */
@Composable
private fun NoticeBar(m: AppModel, modifier: Modifier) {
    val n = m.notice ?: return
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(n) {
        val usual = if (n.action == null) 4000L else 7000L
        delay(
            accessibility?.calculateRecommendedTimeoutMillis(
                usual,
                containsText = true,
                containsControls = n.action != null,
            ) ?: usual
        )
        if (m.notice === n) m.notice = null
    }
    Row(
        modifier
            .widthIn(max = 540.dp)
            .shadow(12.dp, Glass.field)
            .background(Hue.raised, Glass.field)
            .border(1.dp, Hue.line, Glass.field)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .pointerInput(Unit) {}
            .heightIn(min = 48.dp)
            .padding(start = 16.dp, end = if (n.action == null) 16.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            n.text,
            Modifier.weight(1f, fill = false).padding(vertical = 12.dp),
            style = Type.small,
        )
        n.action?.let { label ->
            TextButton({
                m.notice = null
                n.act()
            }) {
                Text(label, style = Type.strong)
            }
        }
    }
}

/** Says on the map why it is empty or old. Otherwise a failed update looks like an empty sky. */
@Composable
private fun TrafficNotice(
    m: AppModel,
    source: GraphicsLayer?,
    modifier: Modifier,
    ends: (Int) -> Unit,
) {
    val reason = m.trafficError ?: return
    DisposableEffect(Unit) { onDispose { ends(0) } }
    val now = rememberNow()
    GlassSurface(
        source,
        modifier
            .onGloballyPositioned { ends(it.boundsInRoot().bottom.roundToInt()) }
            .widthIn(max = 420.dp),
        shape = Glass.field,
    ) {
        Column(
            // Large text on a low window does not fit at once.
            Modifier.verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                m.traffic?.let {
                    val minutes = Duration.between(it.at, now).toMinutes().toInt()
                    Strings[R.string.positions_from, minutes.coerceAtLeast(1).asDuration()]
                } ?: Strings[R.string.no_live_aircraft],
                style = Type.strong,
            )
            Text(
                reason,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = Type.small,
                color = Hue.muted,
            )
            if (m.zoomHelps)
                QuietButton(
                    Strings[R.string.zoom_in_live],
                    Modifier.padding(top = 4.dp),
                    Ico.target.takeIf { LocalDensity.current.fontScale < 1.3f },
                ) {
                    m.zoomIn()
                }
        }
    }
}

@Composable
private fun PageBody(m: AppModel) =
    when (val p = m.page) {
        Page.Trips -> TripsScreen(m)
        Page.Explore -> ExploreScreen(m)
        Page.Logbook -> LogbookScreen(m)
        Page.Search -> SearchScreen(m)
        Page.Sources -> SourcesScreen(m)
        Page.Filters -> FiltersScreen(m)
        is Page.Flight -> FlightScreen(m, p.id)
        is Page.Aircraft -> AircraftScreen(m)
        is Page.AirportInfo -> AirportScreen(m, p.icao)
    }

@Composable
private fun Dock(
    current: Page,
    source: GraphicsLayer?,
    vertical: Boolean,
    modifier: Modifier,
    select: (Page) -> Unit,
) {
    GlassSurface(source, modifier) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 7.dp, vertical = 6.dp)) {
            val slot = (if (vertical) maxHeight else maxWidth) / tabs.size
            val labels =
                listOf(
                    Strings[R.string.tab_trips],
                    Strings[R.string.tab_explore],
                    Strings[R.string.tab_logbook],
                    Strings[R.string.search],
                )
            val icons = listOf(Ico.ticket, Ico.compass, Ico.book, Ico.search)
            val style = tabStyle(labels, if (vertical) maxWidth else slot)
            val index = tabs.indexOf(current)
            val near by
                animateDpAsState(
                    slot * index,
                    spring(dampingRatio = .8f, stiffness = Spring.StiffnessMediumLow),
                    label = "Active tab",
                )
            // The trailing edge catches up as the selection settles into its slot.
            val tail by
                animateDpAsState(
                    slot * index,
                    spring(dampingRatio = .8f, stiffness = Spring.StiffnessLow),
                    label = "Tab trailing edge",
                )
            val length = slot + maxOf(near, tail) - minOf(near, tail)
            Spacer(
                Modifier.offset {
                        val at = minOf(near, tail).roundToPx()
                        if (vertical) IntOffset(0, at) else IntOffset(at, 0)
                    }
                    .then(
                        if (vertical) Modifier.fillMaxWidth().height(length)
                        else Modifier.fillMaxHeight().width(length)
                    )
                    .glass(fill = Glass.lens, rim = Glass.rim)
            )
            if (vertical)
                Column(Modifier.fillMaxSize().selectableGroup()) {
                    tabs.forEachIndexed { i, page ->
                        Tab(
                            current == page,
                            icons[i],
                            labels[i],
                            style,
                            Modifier.weight(1f).fillMaxWidth(),
                        ) {
                            select(page)
                        }
                    }
                }
            else
                Row(Modifier.fillMaxSize().selectableGroup()) {
                    tabs.forEachIndexed { i, page ->
                        Tab(
                            current == page,
                            icons[i],
                            labels[i],
                            style,
                            Modifier.weight(1f).fillMaxHeight(),
                        ) {
                            select(page)
                        }
                    }
                }
        }
    }
}

/** Large text grows the labels together, as far as the longest one fits its rounded tab. */
@Composable
private fun tabStyle(labels: List<String>, slot: Dp): TextStyle {
    val base = Type.strong.copy(fontSize = 12.sp)
    val measurer = rememberTextMeasurer()
    val widest = labels.maxOf { measurer.measure(it, base, maxLines = 1).size.width }
    val room = with(LocalDensity.current) { (slot - 20.dp).toPx() }
    return if (widest <= room) base else base.copy(fontSize = base.fontSize * (room / widest))
}

@Composable
private fun Tab(
    on: Boolean,
    icon: ImageVector,
    label: String,
    style: TextStyle,
    modifier: Modifier,
    select: () -> Unit,
) {
    Column(
        modifier.clip(CircleShape).selectable(selected = on, role = Role.Tab, onClick = select),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(25.dp), tint = if (on) Hue.amber else Hue.text)
        Text(
            label,
            style = style,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            color = if (on) Hue.amber else Hue.text,
        )
    }
}
