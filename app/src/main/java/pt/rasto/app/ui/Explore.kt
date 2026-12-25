package pt.rasto.app.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.YearMonth
import pt.rasto.app.R
import pt.rasto.app.Strings
import pt.rasto.app.Watch
import pt.rasto.app.data.*
import pt.rasto.app.domain.*

@Composable
fun ExploreScreen(m: AppModel) {
    LaunchedEffect(m.ready) { if (m.ready) m.loadExplore() }
    var q by remember { mutableStateOf("") }
    var picking by remember(LocalTabTaps.current) { mutableStateOf(false) }
    if (picking) {
        PlacePicker(m, Strings[R.string.which_airport], { picking = false }) {
            picking = false
            m.openAirport(it.airports[0])
        }
        return
    }
    Screen(Strings[R.string.tab_explore]) {
        item {
            Panel(icon = Ico.search, title = Strings[R.string.find_in_air]) {
                Input(q, { q = it.uppercase() }, Strings[R.string.find_hint])
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MainButton(Strings[R.string.find], enabled = q.length > 2) { m.findLive(q) }
                    QuietButton(Strings[R.string.see_airport], icon = Ico.target) { picking = true }
                }
                m.traffic?.let {
                    Note(
                        Strings.plural(
                            R.plurals.aircraft_received,
                            it.aircraft.size,
                            it.aircraft.size.grouped(),
                            it.source,
                        )
                    )
                }
                m.trafficError?.let { Note(it, Hue.warn) }
            }
        }
        if (m.emergencies.isNotEmpty())
            item {
                Panel(icon = Ico.alert, title = Strings[R.string.emergency_codes]) {
                    m.emergencies.forEach { a ->
                        Row(
                            Modifier.opens {
                                m.aim = Aim(listOf(a.pos), 7.0)
                                m.select(a)
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                a.callsign.ifBlank { a.reg ?: a.hex },
                                style = Type.mono,
                                modifier = Modifier.weight(1f),
                            )
                            Tag(a.emergency.orEmpty(), Hue.bad)
                        }
                    }
                    Note(Strings[R.string.emergency_note])
                }
            }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        Strings[R.string.airports_now],
                        Modifier.semantics { heading() },
                        style = Type.title,
                    )
                    Text(
                        Strings[R.string.airports_now_subtitle],
                        style = Type.small,
                        color = Hue.muted,
                    )
                }
                RoundButton(Ico.refresh, Strings[R.string.refresh]) { m.loadExplore(true) }
            }
        }
        if (m.statuses is Load.Ok)
            item {
                // The dots that the map shows while this page is open.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    MapKey(Severity.MAJOR.color, Strings[R.string.key_major])
                    MapKey(Severity.MINOR.color, Strings[R.string.key_minor])
                    MapKey(Severity.OK.color, Strings[R.string.key_ok])
                    MapKey(Severity.UNKNOWN.color, Strings[R.string.no_data])
                }
            }
        item {
            LoadView(m.statuses, Strings[R.string.reading_airports], m) { l ->
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(
                        l.filter { it.severity.rank > 1 }.ifEmpty { l.take(8) },
                        key = { it.airport.icao },
                    ) {
                        StatusCard(m, it)
                    }
                }
            }
        }
        item {
            Column {
                Text(
                    Strings[R.string.airlines_in_air],
                    Modifier.semantics { heading() },
                    style = Type.title,
                )
                Text(
                    Strings[R.string.airlines_in_air_subtitle],
                    style = Type.small,
                    color = Hue.muted,
                )
            }
        }
        item {
            LoadView(m.airborne, Strings[R.string.counting_aircraft], m) { l ->
                val max = l.firstOrNull()?.second ?: 1
                Panel {
                    l.take(12).forEach { (a, n) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                a.name,
                                style = Type.small,
                                modifier = Modifier.width(140.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Box(Modifier.weight(1f)) {
                                Box(
                                    Modifier.fillMaxWidth(n / max.toFloat())
                                        .height(10.dp)
                                        .background(
                                            Hue.sky,
                                            androidx.compose.foundation.shape.RoundedCornerShape(
                                                3.dp
                                            ),
                                        )
                                )
                            }
                            Text(
                                "$n",
                                style = Type.mono,
                                modifier = Modifier.padding(start = 10.dp),
                            )
                        }
                    }
                }
            }
        }
        // The map's own button for this hides behind the open panel.
        item {
            Panel(
                icon = Ico.gear,
                title = Strings[R.string.data_sources],
                action = { Icon(Ico.forward, null, Modifier.size(18.dp), tint = Hue.amber) },
                onClick = { m.open(Page.Sources) },
            ) {
                Note(Strings[R.string.sources_subtitle])
            }
        }
    }
}

@Composable
private fun StatusCard(m: AppModel, s: AirportStatus) =
    Panel(Modifier.width(270.dp).height(190.dp), onClick = { m.openAirport(s.airport) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.airport.iata, style = Type.code, modifier = Modifier.weight(1f))
            Tag(s.title, s.severity.color)
        }
        Text(s.airport.cityName, style = Type.small, color = Hue.muted)
        s.lines.take(3).forEach { (k, v) ->
            Row {
                Text(k, style = Type.small, color = Hue.muted, modifier = Modifier.weight(1f))
                Text(v, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        s.metar?.let {
            Text(
                "${it.tempC?.toInt() ?: "—"}°, ${Weather.describe(it)}",
                style = Type.small,
                color = Hue.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

@Composable
fun AircraftScreen(m: AppModel) {
    val a = m.selected ?: return
    val saved by m.store.data.collectAsStateWithLifecycle()
    val r = m.selectedRoute.value
    val i = m.selectedInfo.value
    val context = LocalContext.current
    Column {
        Header(
            a.callsign.ifBlank { a.reg ?: a.hex.uppercase() },
            listOfNotNull(
                    r?.airline?.name ?: m.dir.airline(a.callsign.take(3))?.name,
                    r?.iataNumber?.let { FlightNumber.parse(it)?.toString() ?: it },
                )
                .joinToString(", "),
            { m.back() },
        ) {
            RoundButton(Ico.target, Strings[R.string.center_aircraft]) {
                m.aim = Aim(listOf(a.pos), m.view?.zoom ?: 7.0)
            }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            a.emergency?.let {
                item {
                    Panel {
                        Text(
                            Strings[R.string.squawk_meaning, a.squawk, it],
                            style = Type.strong,
                            color = Hue.bad,
                        )
                    }
                }
            }
            item {
                if (r?.from != null && r.to != null)
                    Panel {
                        val left = Geo.distanceKm(a.pos, r.to.pos)
                        val total = Geo.distanceKm(r.from.pos, a.pos) + left
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(r.from.iata, style = Type.code)
                                Text(r.from.cityName, style = Type.small, color = Hue.muted)
                            }
                            Icon(Ico.plane, null, tint = Hue.sky)
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                Text(r.to.iata, style = Type.code)
                                Text(r.to.cityName, style = Type.small, color = Hue.muted)
                            }
                        }
                        LinearProgressIndicator(
                            { ((total - left) / total).toFloat() },
                            Modifier.fillMaxWidth(),
                            color = Hue.sky,
                            trackColor = Hue.raised,
                        )
                        distanceLeft(a, r.to)?.let { Note(it) }
                        val number = r.iataNumber ?: a.callsign
                        val today = java.time.LocalDate.now(r.from.zone)
                        SaveButton(
                            m,
                            saved.flights.same(number, today, r.from.icao),
                            Strings[R.string.save_to_trips],
                        ) {
                            m.addByNumber(number, today) {}
                        }
                    }
                else
                    Panel {
                        LoadView(m.selectedRoute, Strings[R.string.finding_route], m) {
                            Text(
                                Strings[R.string.unknown_route],
                                style = Type.body,
                                color = Hue.muted,
                            )
                        }
                    }
            }
            item {
                Panel(icon = Ico.chart, title = Strings[R.string.live]) {
                    Facts(
                        3,
                        Strings[R.string.altitude] to
                            if (a.onGround) Strings[R.string.on_ground_inline]
                            else "${a.altFt?.grouped() ?: "—"} ft",
                        Strings[R.string.speed] to "${a.speedKt?.toInt() ?: "—"} kt",
                        Strings[R.string.heading] to "${a.track?.toInt() ?: "—"}°",
                        Strings[R.string.climb] to "${a.climbFpm?.grouped() ?: "—"} ft/min",
                        "Mach" to
                            (a.mach?.let { String.format(Strings.locale, "%.2f", it) } ?: "—"),
                        "Squawk" to (a.squawk ?: "—"),
                    )
                    a.selectedAltFt?.let {
                        Note(Strings[R.string.selected_altitude, it.grouped()])
                    }
                }
            }
            m.trail?.let { t ->
                if (t.altitudesFt.size > 3)
                    item {
                        Panel(icon = Ico.waves, title = Strings[R.string.flight_profile]) {
                            // The trail is a few seconds behind the live altitude above.
                            val now = a.altFt?.takeIf { !a.onGround && it != t.altitudesFt.last() }
                            AltitudeProfile(t.altitudesFt + listOfNotNull(now))
                        }
                    }
            }
            item {
                Panel(icon = Ico.plane, title = Strings[R.string.aircraft]) {
                    val name =
                        Airframe.name(a.type)
                            ?: Airframe.name(i?.icaoType)
                            ?: i?.model
                            ?: a.type
                            ?: Strings[R.string.unknown_type]
                    Text(name, style = Type.title)
                    m.liveries
                        .of(
                            a.type ?: i?.icaoType,
                            Liveries.operator(a.callsign),
                            i?.operator,
                            r?.airline?.icao,
                        )
                        ?.let { SideView(it, name, m.dir.airline(it.airline)?.name) }
                    Facts(
                        2,
                        Strings[R.string.registration] to (a.reg ?: i?.reg ?: "—"),
                        Strings[R.string.hex_code] to a.hex.uppercase(),
                    )
                    i?.owner?.let { Fact(Strings[R.string.registered_operator], it) }
                    val reg = a.reg ?: i?.reg
                    if (reg != null)
                        QuietButton(Strings[R.string.photos]) {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    "https://www.planespotters.net/search?q=$reg".toUri(),
                                )
                            )
                        }
                }
            }
        }
    }
}

@Composable
private fun AltitudeProfile(alt: List<Int>) {
    val spoken = Strings[R.string.profile_description, alt.last().grouped(), alt.max().grouped()]
    Canvas(Modifier.fillMaxWidth().height(80.dp).semantics { contentDescription = spoken }) {
        val max = (alt.max()).coerceAtLeast(1000).toFloat()
        fun at(i: Int) =
            Offset(size.width * i / (alt.size - 1), size.height * (1 - alt[i] / max * .95f))
        for (i in 1..alt.lastIndex) drawLine(
            altitudeHue(alt[i]),
            at(i - 1),
            at(i),
            2.5.dp.toPx(),
            androidx.compose.ui.graphics.StrokeCap.Round,
        )
    }
    Note(Strings[R.string.highest_altitude, alt.max().grouped()])
    AltitudeKey()
}

/** What the colours of callsigns and trails mean on the map. */
@Composable
private fun AltitudeKey() =
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        altitudeBands.forEachIndexed { i, (from, color) ->
            val to = altitudeBands.getOrNull(i + 1)?.first
            MapKey(
                color,
                if (to == null) "${from.grouped()}+" else "${from.grouped()}–${to.grouped()}",
            )
        }
    }

@Composable
fun AirportScreen(m: AppModel, icao: String) {
    val a = m.dir.airport(icao) ?: return
    var dep by remember { mutableStateOf(true) }
    var raw by remember(icao) { mutableStateOf(false) }
    val now = rememberNow()
    val near =
        m.traffic
            ?.takeIf { !it.wide }
            ?.aircraft
            .orEmpty()
            .filter { !it.onGround && Geo.distanceKm(it.pos, a.pos) < 60 }
    Column {
        Header(
            "${a.iata}, ${a.cityName}",
            Strings[R.string.airport_local_time, a.name, now.clock(a.zone)],
            { m.back() },
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            m.statuses.value
                ?.firstOrNull { it.airport.icao == icao && it.official }
                ?.let { s ->
                    item {
                        Panel(icon = Ico.alert, title = Strings[R.string.faa_notice]) {
                            Text(s.title, style = Type.title, color = s.severity.color)
                            s.lines.forEach { (k, v) -> Fact(k, v) }
                        }
                    }
                }
            item {
                Panel(icon = Ico.rain, title = Strings[R.string.airport_weather]) {
                    LoadView(m.airportMetar, Strings[R.string.reading_observation], m) { w ->
                        if (w == null)
                            Text(
                                Strings[R.string.no_observations],
                                style = Type.body,
                                color = Hue.muted,
                            )
                        else {
                            Text(
                                "${w.tempC?.toInt() ?: "—"}°, ${Weather.describe(w)}",
                                style = Type.title,
                            )
                            Facts(
                                3,
                                Strings[R.string.wind] to
                                    "${w.windDir ?: "—"}° ${w.windKt ?: 0} kt" +
                                        (w.gustKt?.let { " (${Strings[R.string.gusts_short, it]})" }
                                            ?: ""),
                                Strings[R.string.visibility] to Weather.visibility(w),
                                "QNH" to "${w.qnh?.toInt() ?: "—"}",
                            )
                        }
                    }
                    val reports = listOfNotNull(m.airportMetar.value?.raw, m.airportTaf)
                    if (reports.isNotEmpty())
                        QuietButton(
                            Strings[if (raw) R.string.hide_reports else R.string.show_reports]
                        ) {
                            raw = !raw
                        }
                    if (raw)
                        reports.forEach {
                            Text(
                                it,
                                style = Type.small.copy(fontFamily = FontFamily.Monospace),
                                color = Hue.muted,
                            )
                        }
                }
            }
            item {
                Panel(icon = Ico.ticket, title = Strings[R.string.flight_board]) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip(Strings[R.string.departures], dep) { dep = true }
                        Chip(Strings[R.string.arrivals], !dep) { dep = false }
                    }
                    val l = if (dep) m.departures else m.arrivals
                    if (l is Load.Idle) {
                        if (m.hasKey(AppModel.AERO))
                            QuietButton(Strings[R.string.load_12_hours]) {
                                m.loadBoard(a, dep)
                            }
                        else {
                            Note(Strings[R.string.needs_aerodatabox_key])
                            QuietButton(Strings[R.string.add_key], icon = Ico.gear) {
                                m.open(Page.Sources)
                            }
                        }
                    }
                    LoadView(l, Strings[R.string.reading_board], m) { rows ->
                        if (rows.isEmpty()) Note(Strings[R.string.no_upcoming_flights])
                        rows
                            .sortedBy { (if (dep) it.dep else it.arr).scheduled }
                            .take(60)
                            .forEach { f ->
                                val mv = if (dep) f.dep else f.arr
                                val other = if (dep) f.arr else f.dep
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        mv.scheduled.clock(a.zone),
                                        style = Type.mono,
                                        modifier = Modifier.width(58.dp),
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            other.airport?.cityName ?: "—",
                                            style = Type.strong,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            listOfNotNull(
                                                    f.number,
                                                    mv.gate?.let {
                                                        Strings[R.string.gate_inline, it]
                                                    },
                                                )
                                                .joinToString(", "),
                                            style = Type.small,
                                            color = Hue.muted,
                                        )
                                    }
                                    Tag(
                                        if ((mv.delayMin ?: 0) >= 15) "+${mv.delayMin} min"
                                        else Schedules.label(f.status),
                                        if (f.status == "Canceled") Hue.bad
                                        else if ((mv.delayMin ?: 0) >= 15) Hue.warn else Hue.good,
                                    )
                                }
                            }
                    }
                }
            }
            if (near.isNotEmpty())
                item {
                    Panel(icon = Ico.plane, title = Strings[R.string.flying_nearby]) {
                        Column {
                            near
                                .sortedBy { it.altFt }
                                .take(10)
                                .forEach { p ->
                                    Row(
                                        Modifier.opens { m.select(p) },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            p.callsign.ifBlank { p.reg ?: p.hex },
                                            style = Type.mono,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            "${p.type ?: ""}  ${p.altFt?.grouped() ?: "—"} ft",
                                            style = Type.mono,
                                            color = Hue.muted,
                                        )
                                    }
                                }
                        }
                    }
                }
            if (m.destinations.isNotEmpty())
                item {
                    Panel(
                        icon = Ico.route,
                        title =
                            Strings.plural(
                                R.plurals.known_destinations,
                                m.destinations.size,
                                m.destinations.size,
                            ),
                    ) {
                        Column {
                            m.destinations.take(25).forEach { (d, l) ->
                                Row(
                                    Modifier.opens {
                                        m.form =
                                            m.form.copy(from = m.dir.place(a), to = m.dir.place(d))
                                        m.open(Page.Search)
                                        m.search()
                                    },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        d.iata,
                                        style = Type.mono,
                                        color = Hue.amber,
                                        modifier = Modifier.width(52.dp),
                                    )
                                    Text(
                                        d.cityName,
                                        style = Type.body,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        Strings.plural(R.plurals.airlines, l.size, l.size),
                                        style = Type.small,
                                        color = Hue.muted,
                                    )
                                }
                            }
                        }
                    }
                }
        }
    }
}

@Composable
fun FiltersScreen(m: AppModel) {
    val s by m.store.data.collectAsStateWithLifecycle()
    val f = s.filter
    fun set(n: RadarFilter) = m.store.edit { it.copy(filter = n) }
    Column {
        Header(Strings[R.string.radar_filters], Strings[R.string.applies_to_map], { m.back() }) {
            if (f.active) TextButton({ set(RadarFilter()) }) { Text(Strings[R.string.clear]) }
        }
        Column(
            Modifier.verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            m.traffic?.let { t ->
                val n = t.aircraft.count(f::accepts)
                Note(
                    if (n == 0) Strings[R.string.filter_none]
                    else Strings[R.string.filter_count, n.grouped(), t.aircraft.size.grouped()],
                    if (n == 0) Hue.warn else Hue.muted,
                )
            }
            Panel(
                title =
                    Strings[
                        R.string.altitude_range,
                        f.minAltFt.grouped(),
                        if (f.maxAltFt >= 45000) Strings[R.string.or_more, 45000.grouped()]
                        else f.maxAltFt.grouped()]
            ) {
                RangeSlider(
                    f.minAltFt.toFloat()..f.maxAltFt.toFloat(),
                    { r ->
                        set(
                            f.copy(
                                minAltFt = (r.start / 1000).toInt() * 1000,
                                maxAltFt = (r.endInclusive / 1000).toInt() * 1000,
                            )
                        )
                    },
                    valueRange = 0f..45000f,
                )
                Note(Strings[R.string.altitude_key])
                AltitudeKey()
            }
            Panel(title = Strings[R.string.airline_and_type]) {
                Input(
                    f.airline,
                    { set(f.copy(airline = it.uppercase().take(3))) },
                    Strings[R.string.airline_code_hint],
                )
                Input(
                    f.type,
                    { set(f.copy(type = it.uppercase().take(4))) },
                    Strings[R.string.aircraft_type_hint],
                )
                Note(Strings[R.string.type_note])
            }
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        Strings[R.string.show_on_ground],
                        style = Type.body,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(f.ground, { set(f.copy(ground = it)) })
                }
            }
        }
    }
}

@Composable
fun SourcesScreen(m: AppModel) {
    val s by m.store.data.collectAsStateWithLifecycle()
    val context = LocalContext.current
    fun web(u: String) = context.startActivity(Intent(Intent.ACTION_VIEW, u.toUri()))
    val ask =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            m.store.edit { it.copy(notify = ok) }
            Watch.schedule(context, ok)
            if (!ok) m.notice = Notice(Strings[R.string.notifications_denied])
        }
    Column {
        Header(Strings[R.string.data_sources], Strings[R.string.sources_subtitle], { m.back() })
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                KeyPanel(
                    m,
                    AppModel.AERO,
                    "AeroDataBox",
                    Strings[R.string.aerodatabox_about],
                    s.secrets.containsKey(AppModel.AERO),
                    Strings[R.string.aerodatabox_key],
                ) {
                    web("https://rapid.aerodatabox.com/")
                }
                if (s.secrets.containsKey(AppModel.AERO))
                    Note(
                        Strings[
                            R.string.units_used,
                            if (s.unitsMonth == YearMonth.now().toString()) s.units else 0]
                    )
            }
            item {
                KeyPanel(
                    m,
                    AppModel.DUFFEL,
                    "Duffel",
                    Strings[R.string.duffel_about],
                    s.secrets.containsKey(AppModel.DUFFEL),
                    Strings[R.string.duffel_key],
                ) {
                    web("https://duffel.com/")
                }
            }
            item {
                Panel(icon = Ico.bell, title = Strings[R.string.alerts]) {
                    // The checks ask AeroDataBox. Without its key they would do nothing.
                    val possible = s.secrets.containsKey(AppModel.AERO)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            Strings[R.string.alerts_switch],
                            style = Type.body,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            s.notify && possible,
                            { on ->
                                if (on && Build.VERSION.SDK_INT >= 33)
                                    ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                                else {
                                    m.store.edit { it.copy(notify = on) }
                                    Watch.schedule(context, on)
                                }
                            },
                            enabled = possible,
                        )
                    }
                    Note(Strings[if (possible) R.string.alerts_note else R.string.alerts_need_key])
                }
            }
            item {
                Panel(icon = Ico.compass, title = Strings[R.string.sources_keyless]) {
                    listOf(
                            Strings[R.string.source_positions],
                            Strings[R.string.source_routes],
                            Strings[R.string.source_airports],
                            Strings[R.string.source_weather],
                            Strings[R.string.source_us_delays],
                            Strings[R.string.source_rain],
                            Strings[R.string.source_map],
                        )
                        .forEach { Text(it, style = Type.small, color = Hue.muted) }
                }
            }
            item {
                Note(Strings[R.string.keys_note])
            }
        }
    }
}

@Composable
private fun KeyPanel(
    m: AppModel,
    id: String,
    name: String,
    about: String,
    has: Boolean,
    label: String,
    onGet: () -> Unit,
) {
    var v by remember { mutableStateOf("") }
    Panel(
        icon = Ico.gear,
        title = name,
        action = {
            Tag(
                if (has) Strings[R.string.key_active] else Strings[R.string.key_missing],
                if (has) Hue.good else Hue.muted,
            )
        },
    ) {
        Text(about, style = Type.body, color = Hue.muted)
        if (has)
            QuietButton(Strings[R.string.remove_key], icon = Ico.trash) {
                m.store.setSecret(id, "")
            }
        else {
            Input(v, { v = it }, label, secret = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MainButton(Strings[R.string.save_key], enabled = v.length > 10) {
                    m.store.setSecret(id, v)
                    v = ""
                    m.notice = Notice(Strings[R.string.key_saved, name])
                }
                QuietButton(Strings[R.string.get_key], onClick = onGet)
            }
        }
    }
}
