package pt.rasto.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
            remember(m.traffic, saved.filter, selectedHex) {
                m.traffic?.aircraft.orEmpty().filter {
                    saved.filter.accepts(it) || it.hex == selectedHex
                }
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
            selectedHex,
            m.trail,
            lines,
            dots,
            m.radar,
            m.sigmets,
            m.night,
        )
    }

    ShellFrame(m, saved.filter.active) { bottom ->
        MapLayer(
            scene,
            m.aim,
            bottom,
            hubs,
            m.liveries,
            Modifier.fillMaxSize(),
            m::moved,
            { h -> m.traffic?.aircraft?.firstOrNull { it.hex == h }?.let(m::select) },
            { c -> m.dir.airport(c)?.let(m::openAirport) },
            { m.toast = Strings[R.string.map_offline] },
        )
    }
}

private val dockHeight = 70.dp
private val dockMargin = 10.dp
private val dockSpace = dockHeight + dockMargin + 8.dp
private val tabs = listOf(Page.Trips, Page.Explore, Page.Logbook, Page.Search)

/** The app's frame: the map behind, a sliding sheet with three heights and the navigation bar. */
@Composable
fun ShellFrame(
    m: AppModel,
    filtered: Boolean,
    startExpanded: Boolean = false,
    map: @Composable (Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().background(Hue.ink)) {
        val h = constraints.maxHeight.toFloat()
        val top =
            with(density) { (WindowInsets.statusBars.getTop(this) + 12.dp.toPx()).coerceAtMost(h) }
        val nav = WindowInsets.navigationBars.getBottom(density)
        val ime = WindowInsets.ime.getBottom(density)
        val reserved = with(density) { dockSpace.roundToPx() }
        val bottom = (h - maxOf(nav, ime) - reserved).coerceAtLeast(top)
        val minPanelHeight = with(density) { 240.dp.toPx() }
        // Keep the map camera steady while the keyboard changes the available panel height.
        val mapMiddle =
            minOf((h - nav) * .45f, h - nav - reserved - minPanelHeight).coerceAtLeast(top)
        val middle = minOf(mapMiddle, bottom - minPanelHeight).coerceAtLeast(top)
        val stops = SheetStops(top, middle, bottom)
        val sheet = remember {
            SheetMotion(scope, stops, if (startExpanded) SheetLevel.Expanded else SheetLevel.Middle)
        }
        SideEffect { sheet.resize(stops) }
        val threshold = with(density) { 500.dp.toPx() }
        val closed = sheet.level == SheetLevel.Hidden
        val hidden by remember(sheet, bottom) { derivedStateOf { sheet.y >= bottom } }
        val focus = LocalFocusManager.current
        LaunchedEffect(closed) { if (closed) focus.clearFocus(force = true) }
        LaunchedEffect(m.page, m.panelRequest) {
            if (m.page == Page.Search) sheet.move(SheetLevel.Expanded)
            else if (sheet.level == SheetLevel.Hidden) sheet.move(SheetLevel.Middle)
        }
        BackHandler(!closed) {
            if (m.stack.size > 1) m.back() else sheet.move(SheetLevel.Hidden)
        }

        val mapLayer = rememberBackdrop()
        Box(Modifier.fillMaxSize().backdrop(mapLayer)) {
            map(if (closed) nav + reserved else (h - mapMiddle).roundToInt())
        }

        GlassSurface(
            mapLayer,
            Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp),
        ) {
            RoundButton(Ico.gear, Strings[R.string.data_sources], grouped = true, size = 54.dp) {
                m.open(Page.Sources)
            }
        }
        val showTools by
            remember(middle, top, density) {
                val limit = with(density) { maxOf(top + 272.dp.toPx(), middle - 16.dp.toPx()) }
                derivedStateOf { sheet.y > limit }
            }
        if (showTools) {
            GlassSurface(
                mapLayer,
                Modifier.align(Alignment.TopEnd).offset {
                    IntOffset(
                        -12.dp.roundToPx(),
                        (sheet.y - 216.dp.toPx()).coerceAtLeast(top + 56.dp.toPx()).roundToInt(),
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
            Modifier.fillMaxWidth()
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
                    Box(Modifier.fillMaxWidth().weight(1f)) { PageBody(m) }
                    if (sheet.level != SheetLevel.Expanded)
                        Spacer(Modifier.height(with(density) { (middle - top).toDp() }))
                }
            }
        }

        val current = m.stack.last { it in tabs }
        Dock(
            current,
            mapLayer,
            closed,
            Modifier.align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = dockMargin)
                .draggable(
                    dragState,
                    Orientation.Vertical,
                    enabled = closed,
                    onDragStopped = { sheet.settle(it, threshold) },
                ),
            resume = { sheet.move(SheetLevel.Middle) },
        ) { target ->
            when {
                target != m.page -> m.tab(target)
                !closed -> sheet.move(SheetLevel.Hidden)
                target == Page.Search -> sheet.move(SheetLevel.Expanded)
                else -> sheet.move(SheetLevel.Middle)
            }
        }
        m.toast?.let { t ->
            LaunchedEffect(t) {
                delay(3500)
                if (m.toast == t) m.toast = null
            }
            Text(
                t,
                Modifier.align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 14.dp, start = 24.dp, end = 76.dp)
                    .background(Hue.panel, Glass.field)
                    .glass(Glass.field, Glass.clear, Glass.rim)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                style = Type.small,
            )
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
    closed: Boolean,
    modifier: Modifier,
    resume: () -> Unit,
    select: (Page) -> Unit,
) {
    GlassSurface(source, modifier.widthIn(max = 540.dp).fillMaxWidth().height(dockHeight)) {
        if (closed) {
            Box(
                Modifier.align(Alignment.TopCenter)
                    .size(72.dp, 14.dp)
                    .clickable(role = Role.Button, onClick = resume)
                    .semantics { contentDescription = Strings[R.string.show_panel] },
                contentAlignment = Alignment.Center,
            ) {
                Spacer(
                    Modifier.size(46.dp, 3.dp).background(Hue.muted.copy(alpha = .5f), CircleShape)
                )
            }
        }
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .padding(horizontal = 7.dp)
                .padding(top = if (closed) 13.dp else 6.dp, bottom = 6.dp)
        ) {
            val slot = maxWidth / tabs.size
            val index = tabs.indexOf(current)
            val left by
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
            Spacer(
                Modifier.offset { IntOffset(minOf(left, tail).roundToPx(), 0) }
                    .width(slot + maxOf(left, tail) - minOf(left, tail))
                    .fillMaxHeight()
                    .glass(fill = Glass.lens, rim = Glass.rim)
            )
            Row(
                Modifier.fillMaxSize().selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Tab(current, Page.Trips, Ico.ticket, Strings[R.string.tab_trips], select)
                Tab(current, Page.Explore, Ico.compass, Strings[R.string.tab_explore], select)
                Tab(current, Page.Logbook, Ico.book, Strings[R.string.tab_logbook], select)
                Tab(current, Page.Search, Ico.search, Strings[R.string.search], select)
            }
        }
    }
}

@Composable
private fun RowScope.Tab(
    current: Page,
    page: Page,
    icon: ImageVector,
    label: String,
    select: (Page) -> Unit,
) {
    val on = current == page
    Column(
        Modifier.weight(1f).fillMaxHeight().clip(CircleShape).selectable(
            selected = on,
            role = Role.Tab,
        ) {
            select(page)
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(25.dp), tint = if (on) Hue.amber else Hue.text)
        Text(
            label,
            style = Type.strong.copy(fontSize = 12.sp),
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            color = if (on) Hue.amber else Hue.text,
        )
    }
}
