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
import androidx.compose.ui.platform.LocalContext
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
    var picking by remember { mutableStateOf(false) }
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
                            Modifier.fillMaxWidth()
                                .clickable {
                                    m.aim = Aim(listOf(a.pos), 7.0)
                                    m.select(a)
                                }
                                .padding(vertical = 8.dp)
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
                    Text(Strings[R.string.airports_now], style = Type.title)
                    Text(
                        Strings[R.string.airports_now_subtitle],
                        style = Type.small,
                        color = Hue.muted,
                    )
                }
                RoundButton(Ico.refresh, Strings[R.string.refresh]) { m.loadExplore(true) }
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
                Text(Strings[R.string.airlines_in_air], style = Type.title)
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
                                            Hue.amber,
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
                            Icon(Ico.plane, null, tint = Hue.amber)
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                Text(r.to.iata, style = Type.code)
                                Text(r.to.cityName, style = Type.small, color = Hue.muted)
                            }
                        }
                        LinearProgressIndicator(
                            { ((total - left) / total).toFloat() },
                            Modifier.fillMaxWidth(),
                            color = Hue.amber,
                            trackColor = Hue.raised,
                        )
                        if (!a.onGround && (a.speedKt ?: 0.0) > 100)
                            Note(
                                Strings[
                                    R.string.distance_left,
                                    left.grouped(),
                                    (left / (a.speedKt!! * Geo.KM_PER_NM) * 60)
                                        .toInt()
                                        .asDuration()]
                            )
                        QuietButton(Strings[R.string.save_to_trips]) {
                            m.addByNumber(
                                r.iataNumber ?: a.callsign,
                                java.time.LocalDate.now(r.from.zone),
                            ) {}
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
                    Row {
                        Fact(
                            Strings[R.string.altitude],
                            if (a.onGround) Strings[R.string.on_ground_inline]
                            else "${a.altFt?.grouped() ?: "—"} ft",
                            Modifier.weight(1f),
                        )
                        Fact(
                            Strings[R.string.speed],
                            "${a.speedKt?.toInt() ?: "—"} kt",
                            Modifier.weight(1f),
                        )
                        Fact(
                            Strings[R.string.heading],
                            "${a.track?.toInt() ?: "—"}°",
                            Modifier.weight(1f),
                        )
                    }
                    Row {
                        Fact(
                            Strings[R.string.climb],
                            "${a.climbFpm?.grouped() ?: "—"} ft/min",
                            Modifier.weight(1f),
                        )
                        Fact(
                            "Mach",
                            a.mach?.let { String.format(Strings.locale, "%.2f", it) } ?: "—",
                            Modifier.weight(1f),
                        )
                        Fact("Squawk", a.squawk ?: "—", Modifier.weight(1f))
                    }
                    a.selectedAltFt?.let {
                        Note(Strings[R.string.selected_altitude, it.grouped()])
                    }
                }
            }
            m.trail?.let { t ->
                if (t.altitudesFt.size > 3)
                    item {
                        Panel(icon = Ico.waves, title = Strings[R.string.flight_profile]) {
                            AltitudeProfile(t.altitudesFt)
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
                    Row {
                        Fact(
                            Strings[R.string.registration],
                            a.reg ?: i?.reg ?: "—",
                            Modifier.weight(1f),
                        )
                        Fact(Strings[R.string.hex_code], a.hex.uppercase(), Modifier.weight(1f))
                    }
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
    Canvas(Modifier.fillMaxWidth().height(80.dp)) {
        val max = (alt.max()).coerceAtLeast(1000).toFloat()
        val p = androidx.compose.ui.graphics.Path()
        alt.forEachIndexed { i, v ->
            val x = size.width * i / (alt.size - 1)
            val y = size.height * (1 - v / max * .95f)
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        drawPath(p, Hue.amber, style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx()))
    }
    Note(Strings[R.string.highest_altitude, alt.max().grouped()])
}

@Composable
fun AirportScreen(m: AppModel, icao: String) {
    val a = m.dir.airport(icao) ?: return
    var dep by remember { mutableStateOf(true) }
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
                            Row {
                                Fact(
                                    Strings[R.string.wind],
                                    "${w.windDir ?: "—"}° ${w.windKt ?: 0} kt" +
                                        (w.gustKt?.let { " (${Strings[R.string.gusts_short, it]})" }
                                            ?: ""),
                                    Modifier.weight(1.3f),
                                )
                                Fact(
                                    Strings[R.string.visibility],
                                    Weather.visibility(w),
                                    Modifier.weight(1.2f),
                                )
                                Fact("QNH", "${w.qnh?.toInt() ?: "—"}", Modifier.weight(.8f))
                            }
                            Text(
                                w.raw,
                                style = Type.small.copy(fontFamily = FontFamily.Monospace),
                                color = Hue.muted,
                            )
                        }
                    }
                    m.airportTaf?.let {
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
                        near
                            .sortedBy { it.altFt }
                            .take(10)
                            .forEach { p ->
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clickable { m.select(p) }
                                        .padding(vertical = 6.dp)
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
                        m.destinations.take(25).forEach { (d, l) ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        m.form =
                                            m.form.copy(from = m.dir.place(a), to = m.dir.place(d))
                                        m.open(Page.Search)
                                        m.search()
                                    }
                                    .padding(vertical = 6.dp)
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
            if (!ok) m.toast = Strings[R.string.notifications_denied]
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            Strings[R.string.alerts_switch],
                            style = Type.body,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            s.notify,
                            { on ->
                                if (on && Build.VERSION.SDK_INT >= 33)
                                    ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                                else {
                                    m.store.edit { it.copy(notify = on) }
                                    Watch.schedule(context, on)
                                }
                            },
                        )
                    }
                    Note(Strings[R.string.alerts_note])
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
                    m.toast = Strings[R.string.key_saved, name]
                }
                QuietButton(Strings[R.string.get_key], onClick = onGet)
            }
        }
    }
}
