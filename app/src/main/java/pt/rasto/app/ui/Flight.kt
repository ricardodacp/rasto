package pt.rasto.app.ui

import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import pt.rasto.app.R
import pt.rasto.app.Strings
import pt.rasto.app.data.*
import pt.rasto.app.domain.*

@Composable
fun <T> LoadView(l: Load<T>, busy: String, m: AppModel, ok: @Composable (T) -> Unit) {
    when (l) {
        Load.Idle -> Unit
        Load.Busy -> Working(busy)
        is Load.Ok -> ok(l.value)
        is Load.Fail -> {
            Note(l.message, Hue.warn)
            if (l.needsKey)
                QuietButton(Strings[R.string.open_data_sources], icon = Ico.gear) {
                    m.open(Page.Sources)
                }
        }
    }
}

@Composable
fun Header(
    title: String,
    subtitle: String,
    onClose: () -> Unit,
    extra: @Composable RowScope.() -> Unit = {},
) =
    Row(
        Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.title)
            if (subtitle.isNotBlank()) Text(subtitle, style = Type.small, color = Hue.muted)
        }
        extra()
        RoundButton(Ico.close, Strings[R.string.close], onClick = onClose)
    }

@Composable
fun FlightScreen(m: AppModel, id: String) {
    val saved by m.store.data.collectAsStateWithLifecycle()
    val f = saved.flights.firstOrNull { it.id == id } ?: return
    val a = m.dir.airport(f.from) ?: return
    val b = m.dir.airport(f.to) ?: return
    val now = rememberNow()
    val x = m.extras(id)
    val context = LocalContext.current
    var asking by remember { mutableStateOf(false) }
    val minutes = AppModel.minutes(f)
    val km = Geo.distanceKm(a.pos, b.pos)

    Column {
        Header(
            "${a.cityName} – ${b.cityName}",
            f.friend?.let {
                Strings[R.string.flight_subtitle_friend, f.number, f.localDate.long(), it]
            } ?: "${f.number}, ${f.localDate.long()}",
            { m.back() },
        ) {
            RoundButton(Ico.share, Strings[R.string.share_flight]) {
                context.startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(
                                Intent.EXTRA_TEXT,
                                "${f.number}, ${a.cityName} – ${b.cityName}, ${f.localDate.long()}\n${Share.link(f, saved.displayName)}",
                            ),
                        Strings[R.string.share_flight],
                    )
                )
            }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(Modifier.fillMaxWidth().clip(TicketShape(64.dp)).background(Hue.card)) {
                    Row(
                        Modifier.height(64.dp).padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            countdown(f, now),
                            style = Type.title,
                            color = Hue.amber,
                            modifier = Modifier.weight(1f),
                        )
                        Tag(statusText(f), statusColor(f))
                    }
                    Dashes(Modifier.padding(horizontal = 16.dp))
                    Column(
                        Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        End(
                            m,
                            a,
                            f.depUtc,
                            f.depNow,
                            f.depTerminal,
                            f.depGate,
                            null,
                            x.metars.value?.get(a.icao),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Ico.plane, null, Modifier.size(16.dp), tint = Hue.amber)
                            Dashes(Modifier.weight(1f))
                            Text(
                                "${minutes?.asDuration() ?: Strings[R.string.about_duration, AppModel.estimateMinutes(a, b).asDuration()]}, ${km.grouped()} km",
                                style = Type.small,
                                color = Hue.muted,
                            )
                        }
                        End(
                            m,
                            b,
                            f.arrUtc,
                            f.arrNow,
                            f.arrTerminal,
                            f.arrGate,
                            f.belt,
                            x.metars.value?.get(b.icao),
                        )
                    }
                }
            }
            if (f.friend == null)
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Input(
                            f.booking,
                            { v ->
                                m.store.change(id) { it.copy(booking = v.uppercase().take(12)) }
                            },
                            Strings[R.string.booking],
                            Modifier.weight(1f),
                        )
                        Input(
                            f.seat,
                            { v -> m.store.change(id) { it.copy(seat = v.uppercase().take(4)) } },
                            Strings[R.string.seat],
                            Modifier.weight(1f),
                        )
                    }
                }
            item {
                Panel(icon = Ico.refresh, title = Strings[R.string.official_status]) {
                    if (m.hasKey(AppModel.AERO)) {
                        Text(
                            f.checkedAt?.let {
                                Strings[
                                    R.string.checked_at,
                                    it.clock(ZoneId.systemDefault()),
                                    Instant.ofEpochSecond(it)
                                        .atZone(ZoneId.systemDefault())
                                        .toLocalDate()
                                        .short()]
                            } ?: Strings[R.string.not_checked],
                            style = Type.body,
                        )
                        LoadView(x.refresh, Strings[R.string.asking_status], m) {}
                        if (x.refresh !is Load.Busy)
                            QuietButton(Strings[R.string.refresh_now], icon = Ico.refresh) {
                                m.refresh(f)
                            }
                    } else {
                        Text(
                            Strings[R.string.status_needs_key],
                            style = Type.body,
                            color = Hue.muted,
                        )
                        QuietButton(Strings[R.string.add_key], icon = Ico.gear) {
                            m.open(Page.Sources)
                        }
                    }
                }
            }
            if (f.friend == null && f.checkedAt == null) item { TicketData(m, f, a, b) }
            item { AircraftCard(f, x) }
            item { CabinCard(f) }
            item { TurbulenceCard(m, f, a, b, x) }
            item { WhereCard(m, f, x) }
            item { PunctualityCard(m, f, x) }
            item { TimelineCard(f, a, b) }
            item {
                val n = FlightNumber.parse(f.number)
                val al by
                    produceState<Airline?>(null, f.number) {
                        value = n?.let {
                            if (it.airline.length == 3) m.dir.airline(it.airline)
                            else m.dir.airlineByIata(it.airline)
                        }
                    }
                Panel(
                    icon = Ico.plane,
                    title = f.airlineName.ifBlank { al?.name ?: Strings[R.string.airline] },
                ) {
                    Row {
                        Fact("IATA", al?.iata ?: f.airlineIata.ifBlank { "—" }, Modifier.weight(1f))
                        Fact("ICAO", al?.icao ?: "—", Modifier.weight(1f))
                        Fact(
                            Strings[R.string.callsign],
                            f.callsign ?: Strings[R.string.not_assigned],
                            Modifier.weight(1.4f),
                        )
                    }
                }
            }
            if (f.friend == null)
                item {
                    Panel(icon = Ico.note, title = Strings[R.string.notes]) {
                        Input(
                            f.notes,
                            { v -> m.store.change(id) { it.copy(notes = v.take(2000)) } },
                            Strings[R.string.notes_hint],
                            lines = 2,
                        )
                    }
                }
            item {
                QuietButton(
                    if (f.friend == null) Strings[R.string.delete_flight]
                    else Strings[R.string.stop_following],
                    Modifier.fillMaxWidth(),
                    Ico.trash,
                ) {
                    asking = true
                }
            }
        }
    }
    if (asking)
        AlertDialog(
            { asking = false },
            {
                TextButton({
                    asking = false
                    m.back()
                    m.store.remove(id)
                }) {
                    Text(
                        if (f.friend == null) Strings[R.string.delete_flight]
                        else Strings[R.string.stop_following],
                        color = Hue.bad,
                    )
                }
            },
            dismissButton = { TextButton({ asking = false }) { Text(Strings[R.string.keep]) } },
            title = { Text("${f.number}, ${f.localDate.long()}") },
            text = { Text(Strings[R.string.delete_warning]) },
        )
}

@Composable
private fun End(
    m: AppModel,
    a: Airport,
    planned: Long?,
    now: Long?,
    terminal: String?,
    gate: String?,
    belt: String?,
    metar: Metar?,
) =
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { m.openAirport(a) },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(a.iata, style = Type.code)
            Spacer(Modifier.width(10.dp))
            Text(
                a.name,
                style = Type.small,
                color = Hue.muted,
                modifier = Modifier.weight(1f),
                maxLines = 2,
            )
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    (now ?: planned).clock(a.zone),
                    style = Type.code,
                    color =
                        if (now != null && planned != null && now - planned >= 900) Hue.warn
                        else Hue.text,
                )
                if (now != null && planned != null && now != planned)
                    Text(
                        Strings[R.string.scheduled_time, planned.clock(a.zone)],
                        style = Type.small,
                        color = Hue.muted,
                    )
            }
        }
        val bits =
            listOfNotNull(
                terminal?.let {
                    if (it.equals("main", true)) Strings[R.string.main_terminal]
                    else Strings[R.string.terminal, it]
                },
                gate?.let { Strings[R.string.gate, it] },
                belt?.let { Strings[R.string.belt, it] },
            )
        if (bits.isNotEmpty())
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                bits.forEach { Tag(it, Hue.sky) }
            }
        if (metar != null)
            Text(
                Strings[R.string.weather_now, metar.tempC?.toInt() ?: "—", Weather.describe(metar)],
                style = Type.small,
                color = Hue.muted,
            )
    }

@Composable
private fun TicketData(m: AppModel, f: SavedFlight, a: Airport, b: Airport) =
    Panel(icon = Ico.ticket, title = Strings[R.string.ticket_details]) {
        var types by remember { mutableStateOf(false) }
        Text(
            Strings[R.string.ticket_help],
            style = Type.body,
            color = Hue.muted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TimeButton(f.depUtc, a.zone, Strings[R.string.departure_local], Modifier.weight(1f)) {
                m.setTimes(f, it, null)
            }
            TimeButton(f.arrUtc, b.zone, Strings[R.string.arrival_local], Modifier.weight(1f)) {
                m.setTimes(f, null, it)
            }
        }
        Box {
            QuietButton(
                Cabin.of(f.aircraftType)?.name ?: Strings[R.string.pick_aircraft],
                Modifier.fillMaxWidth(),
                Ico.plane,
            ) {
                types = true
            }
            DropdownMenu(types, { types = false }, Modifier.heightIn(max = 380.dp)) {
                Cabin.all.forEach { (k, name) ->
                    DropdownMenuItem(
                        { Text(name) },
                        {
                            types = false
                            m.store.change(f.id) { it.copy(aircraftType = k) }
                        },
                    )
                }
            }
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeButton(
    at: Long?,
    zone: ZoneId,
    label: String,
    modifier: Modifier,
    onPick: (java.time.LocalTime) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Hue.raised)
            .clickable { open = true }
            .heightIn(min = 56.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(label, style = Type.small, color = Hue.muted)
        Text(at?.clock(zone) ?: Strings[R.string.pick], style = Type.strong)
    }
    if (open) {
        val t =
            at?.let { Instant.ofEpochSecond(it).atZone(zone).toLocalTime() }
                ?: java.time.LocalTime.NOON
        val s = rememberTimePickerState(t.hour, t.minute, true)
        AlertDialog(
            { open = false },
            {
                TextButton({
                    open = false
                    onPick(java.time.LocalTime.of(s.hour, s.minute))
                }) {
                    Text(Strings[R.string.pick])
                }
            },
            dismissButton = { TextButton({ open = false }) { Text(Strings[R.string.cancel]) } },
            text = { TimePicker(s) },
        )
    }
}

@Composable
private fun AircraftCard(f: SavedFlight, x: FlightExtras) =
    Panel(icon = Ico.plane, title = Strings[R.string.aircraft]) {
        val cabin = Cabin.of(f.aircraftType)
        if (cabin == null && f.aircraftType == null) {
            Text(
                Strings[R.string.aircraft_pending],
                style = Type.body,
                color = Hue.muted,
            )
            return@Panel
        }
        Text(cabin?.name ?: f.aircraftType!!, style = Type.title)
        if (cabin != null) SideView(cabin)
        Row {
            Fact(
                Strings[R.string.registration],
                f.reg ?: Strings[R.string.not_assigned],
                Modifier.weight(1f),
            )
            x.info.value?.owner?.let { Fact(Strings[R.string.operator], it, Modifier.weight(1f)) }
        }
    }

/** Side view drawn from the cabin: length, engines and size change with the type. */
@Composable
fun SideView(c: Cabin) =
    Canvas(
        Modifier.fillMaxWidth().height(120.dp).semantics {
            contentDescription = Strings[R.string.aircraft_profile, c.name]
        }
    ) {
        val scale = (0.55f + c.rows / 60f * .45f).coerceAtMost(1f)
        val len = size.width * scale
        val x0 = (size.width - len) / 2
        val t = len * (.115f - c.rows * .0006f)
        val y = size.height * .66f
        val line = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val body =
            Path().apply {
                moveTo(x0, y + t * .15f)
                cubicTo(
                    x0 + len * .02f,
                    y - t * .5f,
                    x0 + len * .06f,
                    y - t * .5f,
                    x0 + len * .12f,
                    y - t * .5f,
                )
                lineTo(x0 + len * .84f, y - t * .5f)
                lineTo(x0 + len, y - t * .25f)
                cubicTo(
                    x0 + len * .9f,
                    y + t * .35f,
                    x0 + len * .8f,
                    y + t * .5f,
                    x0 + len * .7f,
                    y + t * .5f,
                )
                lineTo(x0 + len * .1f, y + t * .5f)
                cubicTo(
                    x0 + len * .04f,
                    y + t * .5f,
                    x0 + len * .01f,
                    y + t * .4f,
                    x0,
                    y + t * .15f,
                )
                close()
            }
        val fin =
            Path().apply {
                moveTo(x0 + len * .82f, y - t * .5f)
                lineTo(x0 + len * .92f, y - t * 1.75f)
                lineTo(x0 + len * .975f, y - t * 1.75f)
                lineTo(x0 + len * .955f, y - t * .36f)
                close()
            }
        drawPath(fin, Hue.amber)
        drawPath(body, Hue.raised)
        drawPath(body, Hue.text, style = line)
        var wx = x0 + len * .13f
        while (wx < x0 + len * .82f) {
            drawCircle(Hue.sky, 1.5.dp.toPx(), Offset(wx, y - t * .12f))
            wx += len / c.rows * .72f
        }
        drawPath(
            Path().apply {
                moveTo(x0 + len * .4f, y + t * .15f)
                lineTo(x0 + len * .56f, y + t * .15f)
                lineTo(x0 + len * .68f, y + t * .85f)
                lineTo(x0 + len * .62f, y + t * .85f)
                close()
            },
            Hue.muted,
        )
        val engines =
            if (c.rearEngines) listOf(.76f)
            else if (c.engines == 4) listOf(.34f, .47f) else listOf(.4f)
        engines.forEach { e ->
            val ey = if (c.rearEngines) y - t * .5f else y + t * .5f
            drawRoundRect(
                Hue.text,
                Offset(x0 + len * e, ey),
                Size(len * .09f, t * .5f),
                CornerRadius(t * .25f),
            )
        }
    }

@Composable
private fun CabinCard(f: SavedFlight) =
    Panel(icon = Ico.seat, title = Strings[R.string.seats]) {
        val c = Cabin.of(f.aircraftType)
        if (c == null) {
            Text(
                Strings[R.string.cabin_pending],
                style = Type.body,
                color = Hue.muted,
            )
            return@Panel
        }
        val spot = f.seat.ifBlank { null }?.let(c::locate)
        if (spot != null) {
            val (row, column) = spot
            val seat = Strings[R.string.seat_position, f.seat, c.kind(column).label, row, c.rows]
            Text(
                if (row in c.exits) Strings[R.string.seat_exit_row, seat] else seat,
                style = Type.strong,
            )
        } else if (f.seat.isNotBlank()) Note(Strings[R.string.seat_missing, f.seat], Hue.warn)
        CabinView(c, spot)
        Note(Strings[R.string.cabin_note, c.name, c.groups.joinToString("-")])
    }

@Composable
fun CabinView(c: Cabin, spot: Pair<Int, Int>?) =
    Canvas(
        Modifier.fillMaxWidth().height((28 + c.abreast * 11 + c.groups.size * 6).dp).semantics {
            contentDescription = Strings[R.string.cabin_description, c.rows]
        }
    ) {
        val nose = size.width * .07f
        val tail = size.width * .05f
        val step = (size.width - nose - tail) / c.rows
        val gap = 6.dp.toPx()
        val top = 14.dp.toPx()
        val seat = (size.height - 2 * top - gap * (c.groups.size - 1)) / c.abreast
        drawRoundRect(
            Hue.raised,
            size = size,
            cornerRadius = CornerRadius(size.height / 2, size.height / 2),
        )
        for (row in 1..c.rows) {
            var y = top
            var col = 0
            c.groups.forEach { g ->
                repeat(g) {
                    val me = spot?.first == row && spot.second == col
                    val color =
                        if (me) Hue.amber
                        else if (row in c.exits) Hue.sky
                        else if (row <= c.frontRows) Hue.muted else Hue.muted.copy(alpha = .38f)
                    val w = step * (if (me) 1.1f else .72f)
                    val s = seat * (if (me) 1.05f else .78f)
                    drawRoundRect(
                        color,
                        Offset(nose + (row - 1) * step + (step - w) / 2, y + (seat - s) / 2),
                        Size(w, s),
                        CornerRadius(2.dp.toPx()),
                    )
                    y += seat
                    col++
                }
                y += gap
            }
        }
    }

@Composable
private fun TurbulenceCard(m: AppModel, f: SavedFlight, a: Airport, b: Airport, x: FlightExtras) =
    Panel(icon = Ico.waves, title = Strings[R.string.turbulence]) {
        val dep = f.departs
        if (dep == null) {
            Text(Strings[R.string.turbulence_needs_time], style = Type.body, color = Hue.muted)
            return@Panel
        }
        if (f.isPast(Instant.now())) {
            Note(Strings[R.string.flight_over])
            return@Panel
        }
        val days = ChronoUnit.DAYS.between(LocalDate.now(), f.localDate)
        LoadView(x.turbulence, Strings[R.string.reading_wind], m) { t ->
            if (t == null)
                Text(
                    if (days > 14)
                        Strings[R.string.turbulence_opens, f.localDate.minusDays(15).long()]
                    else Strings[R.string.no_wind_data],
                    style = Type.body,
                    color = Hue.muted,
                )
            else {
                Text(outlook(t.points.map { it.bump }), style = Type.title)
                TurbulenceStrip(t.points)
                Row {
                    Text(
                        a.iata,
                        style = Type.small,
                        color = Hue.muted,
                        modifier = Modifier.weight(1f),
                    )
                    Text(b.iata, style = Type.small, color = Hue.muted)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    t.points.map { it.bump }.distinct().sorted().forEach { Tag(it.label, it.color) }
                }
                t.sigmets.forEach {
                    Note(Strings[R.string.official_turbulence_warning, it.name], Hue.warn)
                }
                Note(Strings[R.string.turbulence_note])
            }
        }
    }

@Composable
fun TurbulenceStrip(p: List<TurbulencePoint>) =
    Canvas(
        Modifier.fillMaxWidth().height(56.dp).semantics {
            contentDescription =
                Strings[R.string.turbulence_strip, p.joinToString { it.bump.label }]
        }
    ) {
        val w = size.width / p.size
        p.forEachIndexed { i, q ->
            val h = size.height * (.22f + .26f * q.bump.ordinal)
            drawRoundRect(
                q.bump.color,
                Offset(i * w + w * .12f, size.height - h),
                Size(w * .76f, h),
                CornerRadius(3.dp.toPx()),
            )
        }
    }

@Composable
private fun WhereCard(m: AppModel, f: SavedFlight, x: FlightExtras) =
    Panel(icon = Ico.target, title = Strings[R.string.find_aircraft]) {
        val days = ChronoUnit.DAYS.between(LocalDate.now(), f.localDate)
        if (days > 1) {
            Text(
                Strings[R.string.find_aircraft_later],
                style = Type.body,
                color = Hue.muted,
            )
            return@Panel
        }
        if (f.isPast(Instant.now())) {
            Note(Strings[R.string.flight_over])
            return@Panel
        }
        LoadView(x.plane, Strings[R.string.finding_signal], m) { p ->
            if (p == null)
                Text(
                    Strings[R.string.aircraft_silent],
                    style = Type.body,
                    color = Hue.muted,
                )
            else {
                Text(
                    if (p.onGround) Strings[R.string.on_ground]
                    else
                        Strings[
                            R.string.in_air_at, (p.altFt ?: 0).grouped(), p.speedKt?.toInt() ?: 0],
                    style = Type.strong,
                )
                Note(
                    listOfNotNull(
                            p.reg,
                            p.callsign
                                .ifBlank { null }
                                ?.let { Strings[R.string.callsign_inline, it] },
                        )
                        .joinToString(", ")
                )
                QuietButton(Strings[R.string.show_on_map], icon = Ico.target) {
                    m.aim = Aim(listOf(p.pos), 7.0)
                    m.select(p)
                }
            }
        }
        LoadView(x.legs, Strings[R.string.asking_previous_flights], m) { l ->
            l.forEach { i ->
                Row {
                    Text(
                        "${i.dep.airport?.iata ?: "?"} – ${i.arr.airport?.iata ?: "?"}",
                        style = Type.mono,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${i.dep.best.clock(i.dep.airport?.zone ?: ZoneId.of("UTC"))} – ${i.arr.best.clock(i.arr.airport?.zone ?: ZoneId.of("UTC"))}",
                        style = Type.mono,
                        color = Hue.muted,
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietButton(Strings[R.string.search]) { m.locate(f) }
            if (f.reg != null && m.hasKey(AppModel.AERO) && x.legs !is Load.Ok)
                QuietButton(Strings[R.string.aircraft_flights_today]) { m.loadLegs(f) }
        }
    }

@Composable
private fun PunctualityCard(m: AppModel, f: SavedFlight, x: FlightExtras) =
    Panel(icon = Ico.chart, title = Strings[R.string.arrival_punctuality]) {
        if (x.punctuality is Load.Idle) {
            Text(Strings[R.string.delay_history_of, f.number], style = Type.body, color = Hue.muted)
            if (m.hasKey(AppModel.AERO))
                QuietButton(Strings[R.string.see_history]) { m.loadPunctuality(f) }
            else {
                Note(Strings[R.string.needs_aerodatabox_key])
                QuietButton(Strings[R.string.add_key], icon = Ico.gear) { m.open(Page.Sources) }
            }
        }
        LoadView(x.punctuality, Strings[R.string.asking_history], m) { p ->
            if (p == null)
                Text(
                    Strings[R.string.no_history],
                    style = Type.body,
                    color = Hue.muted,
                )
            else
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    p.onTimePct?.let { Ring(it) }
                    Column {
                        Text(
                            when {
                                p.medianMin >= 15 -> Strings[R.string.usually_late]
                                p.medianMin <= -5 -> Strings[R.string.usually_early]
                                else -> Strings[R.string.usually_on_time]
                            },
                            style = Type.title,
                        )
                        Text(
                            Strings.plural(
                                R.plurals.median_over_flights,
                                p.flights,
                                medianText(p.medianMin),
                                p.flights,
                            ),
                            style = Type.small,
                            color = Hue.muted,
                        )
                    }
                }
        }
    }

@Composable
fun Ring(pct: Int) =
    Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
        val c = if (pct >= 75) Hue.good else if (pct >= 50) Hue.warn else Hue.bad
        Canvas(Modifier.fillMaxSize().padding(5.dp)) {
            val s = Stroke(9.dp.toPx(), cap = StrokeCap.Round)
            drawArc(Hue.raised, 0f, 360f, false, style = s)
            drawArc(c, -90f, 3.6f * pct, false, style = s)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$pct%", style = Type.strong)
            Text(
                Strings[R.string.on_time],
                style =
                    Type.small.copy(
                        fontSize =
                            androidx.compose.ui.unit.TextUnit(
                                11f,
                                androidx.compose.ui.unit.TextUnitType.Sp,
                            )
                    ),
                color = Hue.muted,
            )
        }
    }

@Composable
private fun TimelineCard(f: SavedFlight, a: Airport, b: Airport) =
    Panel(icon = Ico.clock, title = Strings[R.string.flight_times]) {
        if (f.depUtc == null) {
            Text(
                Strings[R.string.times_pending],
                style = Type.body,
                color = Hue.muted,
            )
            return@Panel
        }
        Row {
            Spacer(Modifier.weight(1.3f))
            Text(
                Strings[R.string.scheduled],
                style = Type.small,
                color = Hue.muted,
                modifier = Modifier.weight(1f),
            )
            Text(
                Strings[R.string.actual],
                style = Type.small,
                color = Hue.muted,
                modifier = Modifier.weight(1f),
            )
        }
        @Composable
        fun row(name: String, plan: Long?, now: Long?, z: ZoneId, done: Boolean) =
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1.3f), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(8.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(if (done) Hue.good else Hue.line)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(name, style = Type.body)
                }
                Text(plan?.clock(z) ?: "—", style = Type.mono, modifier = Modifier.weight(1f))
                Text(now?.clock(z) ?: "—", style = Type.mono, modifier = Modifier.weight(1f))
            }
        val n = Instant.now().epochSecond
        row(
            Strings[R.string.gate_departure],
            f.depUtc,
            f.depNow,
            a.zone,
            f.takeoff != null || f.status in setOf("Departed", "EnRoute", "Approaching", "Arrived"),
        )
        row(Strings[R.string.takeoff], null, f.takeoff, a.zone, (f.takeoff ?: Long.MAX_VALUE) < n)
        row(Strings[R.string.landing], null, f.landing, b.zone, (f.landing ?: Long.MAX_VALUE) < n)
        row(Strings[R.string.gate_arrival], f.arrUtc, f.arrNow, b.zone, f.status == "Arrived")
        Note(Strings[R.string.local_times_note])
    }
