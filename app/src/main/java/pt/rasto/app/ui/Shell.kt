package pt.rasto.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pt.rasto.app.R
import pt.rasto.app.Strings

@Composable
fun Shell(m: AppModel) {
    val saved by m.store.data.collectAsStateWithLifecycle()
    BackHandler(m.stack.size > 1) { m.back() }
    val hubs =
        remember(m.ready) { if (m.ready) m.dir.airports.filter { it.size == 3 } else emptyList() }

    val scene = run {
        val p = m.page
        val mine = saved.flights.filter { it.friend == null }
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
                            mine.filter { !it.isPast(Instant.now()) }.mapNotNull { line(it, false) }
                        Page.Friends ->
                            saved.flights
                                .filter { it.friend != null }
                                .mapNotNull { line(it, false) }
                        Page.Logbook ->
                            mine.filter { it.isPast(Instant.now()) }.mapNotNull { line(it, false) }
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
        val planes =
            remember(m.traffic, saved.filter, m.selected?.hex) {
                m.traffic?.aircraft.orEmpty().filter {
                    saved.filter.accepts(it) || it.hex == m.selected?.hex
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
            m.selected?.hex,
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
            Modifier.fillMaxSize(),
            m::moved,
            { h -> m.traffic?.aircraft?.firstOrNull { it.hex == h }?.let(m::select) },
            { c -> m.dir.airport(c)?.let(m::openAirport) },
            { m.toast = Strings[R.string.map_offline] },
        )
    }
}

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
        val top = with(density) { (WindowInsets.statusBars.getTop(this) + 12.dp.toPx()) }
        val nav = with(density) { WindowInsets.navigationBars.getBottom(this) + 96.dp.toPx() }
        val root = m.stack.size == 1
        val anchors =
            remember(h, top, nav, root) {
                listOf(
                    top,
                    h * .47f,
                    h - nav - with(density) { if (root) 78.dp.toPx() else 108.dp.toPx() },
                )
            }
        val y = remember(h) { Animatable(if (startExpanded) top else h * .47f) }
        var rest by remember(h) { mutableFloatStateOf(y.value) }

        fun settle(velocity: Float) = scope.launch {
            val goal =
                when {
                    velocity < -1200 -> anchors.lastOrNull { it < y.value - 1 } ?: anchors.first()
                    velocity > 1200 -> anchors.firstOrNull { it > y.value + 1 } ?: anchors.last()
                    else -> anchors.minBy { abs(it - y.value) }
                }
            rest = goal
            y.animateTo(
                goal,
                spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow),
                velocity,
            )
        }
        fun drag(d: Float): Float {
            val old = y.value
            val new = (old + d).coerceIn(anchors.first(), anchors.last())
            scope.launch { y.snapTo(new) }
            return new - old
        }

        // The bars report their height after the first frame, so a sheet at rest follows its
        // anchor.
        var placed by remember(h) { mutableStateOf(anchors) }
        LaunchedEffect(anchors) {
            val level = placed.indexOfFirst { abs(it - rest) < 1 }
            placed = anchors
            if (level >= 0 && abs(anchors[level] - rest) >= 1) {
                rest = anchors[level]
                y.snapTo(rest)
            }
        }

        LaunchedEffect(m.page) {
            if (!startExpanded && y.value > anchors[1] + 1 || m.page == Page.Search) {
                rest = if (m.page == Page.Search) anchors[0] else anchors[1]
                y.animateTo(rest)
            }
        }

        map((h - rest).coerceAtMost(h * .55f).roundToInt())

        Row(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp)) {
            RoundButton(Ico.gear, Strings[R.string.data_sources]) { m.open(Page.Sources) }
        }
        Column(
            Modifier.align(Alignment.TopEnd).offset {
                IntOffset(
                    -12.dp.roundToPx(),
                    (y.value - 228.dp.toPx()).coerceAtLeast(top + 56.dp.toPx()).roundToInt(),
                )
            },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (y.value > h * .4f) {
                RoundButton(Ico.filter, Strings[R.string.radar_filters], active = filtered) {
                    m.open(Page.Filters)
                }
                RoundButton(Ico.rain, Strings[R.string.rain_radar], active = m.radar != null) {
                    m.toggleRadar()
                }
                RoundButton(
                    Ico.waves,
                    Strings[R.string.turbulence_warnings],
                    active = m.sigmets.isNotEmpty(),
                ) {
                    m.toggleSigmets()
                }
                RoundButton(Ico.moon, Strings[R.string.show_night], active = m.night) {
                    m.night = !m.night
                }
            }
        }

        val dragState = rememberDraggableState { drag(it) }
        val nested =
            remember(anchors) {
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource) =
                        if (
                            available.y < 0 &&
                                source == NestedScrollSource.UserInput &&
                                y.value > anchors.first()
                        )
                            Offset(0f, drag(available.y))
                        else Offset.Zero

                    override fun onPostScroll(
                        consumed: Offset,
                        available: Offset,
                        source: NestedScrollSource,
                    ) =
                        if (available.y > 0 && source == NestedScrollSource.UserInput)
                            Offset(0f, drag(available.y))
                        else Offset.Zero

                    override suspend fun onPreFling(available: Velocity): Velocity =
                        if (anchors.any { abs(it - y.value) < 1 }) {
                            rest = y.value
                            Velocity.Zero
                        } else {
                            settle(available.y)
                            available
                        }
                }
            }
        Column(
            Modifier.offset { IntOffset(0, y.value.roundToInt()) }
                .fillMaxWidth()
                .height(with(density) { (h - top).toDp() })
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(Hue.panel)
                .nestedScroll(nested)
        ) {
            Box(
                Modifier.fillMaxWidth()
                    .draggable(dragState, Orientation.Vertical, onDragStopped = { settle(it) })
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(44.dp, 4.dp).clip(CircleShape).background(Hue.line))
            }
            Box(Modifier.fillMaxWidth().weight(1f)) { PageBody(m) }
            // Space hidden below the screen while the sheet is not fully open.
            Spacer(Modifier.height(with(density) { (rest - top).coerceAtLeast(0f).toDp() }))
        }

        if (root) Dock(m, Modifier.align(Alignment.BottomCenter))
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
                    .clip(RoundedCornerShape(14.dp))
                    .background(Hue.raised)
                    .border(1.dp, Hue.line, RoundedCornerShape(14.dp))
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
        Page.Friends -> FriendsScreen(m)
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
private fun Dock(m: AppModel, modifier: Modifier) {
    Row(
        modifier
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .fillMaxWidth()
            .height(70.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Hue.raised)
            .border(1.dp, Hue.line, RoundedCornerShape(24.dp))
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab(m, Page.Trips, Ico.ticket, Strings[R.string.tab_trips])
        Tab(m, Page.Friends, Ico.people, Strings[R.string.tab_friends])
        Box(
            Modifier.padding(horizontal = 4.dp)
                .size(54.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Hue.amber)
                .clickable(role = Role.Button) { m.open(Page.Search) }
                .semantics { contentDescription = Strings[R.string.search_trip] },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Ico.search, null, tint = Hue.onAmber)
        }
        Tab(m, Page.Explore, Ico.compass, Strings[R.string.tab_explore])
        Tab(m, Page.Logbook, Ico.book, Strings[R.string.tab_logbook])
    }
}

@Composable
private fun RowScope.Tab(m: AppModel, page: Page, icon: ImageVector, label: String) {
    val on = m.page == page
    Column(
        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).clickable(
            role = Role.Tab
        ) {
            m.tab(page)
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = if (on) Hue.amber else Hue.muted)
        Text(
            label,
            style = Type.small.copy(fontSize = 12.sp),
            color = if (on) Hue.amber else Hue.muted,
        )
    }
}
