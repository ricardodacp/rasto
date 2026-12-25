package pt.rasto.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.delay
import pt.rasto.app.R
import pt.rasto.app.Strings
import pt.rasto.app.data.*
import pt.rasto.app.domain.Geo

/** How often the open tab was tapped again, which takes its page back to the start. */
internal val LocalTabTaps = compositionLocalOf { 0 }

/** The standard list of a screen: a large title and scrollable content. */
@Composable
fun Screen(title: String, onClose: (() -> Unit)? = null, content: LazyListScope.() -> Unit) {
    val list = rememberLazyListState()
    val taps = LocalTabTaps.current
    val before = remember { taps }
    LaunchedEffect(taps) { if (taps != before) list.animateScrollToItem(0) }
    LazyColumn(
        Modifier.fillMaxSize(),
        list,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    Modifier.weight(1f).padding(start = 2.dp, bottom = 2.dp).semantics {
                        heading()
                    },
                    style = Type.hero,
                )
                if (onClose != null)
                    RoundButton(Ico.close, Strings[R.string.close], onClick = onClose)
            }
        }
        content()
    }
}

@Composable
fun rememberNow(): Instant {
    var n by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(20_000)
            n = Instant.now()
        }
    }
    return n
}

@Composable
fun Dashes(modifier: Modifier = Modifier) =
    Canvas(modifier.fillMaxWidth().height(1.dp)) {
        drawLine(
            Hue.line,
            Offset(0f, 0f),
            Offset(size.width, 0f),
            2f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f)),
        )
    }

/**
 * A ticket with a line to tear along. Large text makes the part above taller: the notches follow.
 */
@Composable
fun Ticket(
    minHead: Dp,
    onClick: (() -> Unit)? = null,
    head: @Composable () -> Unit,
    body: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    var cut by remember { mutableStateOf(minHead) }
    val shape = remember(cut) { TicketShape(cut) }
    Column(
        Modifier.fillMaxWidth()
            .glass(shape, Glass.ticket, Glass.rim)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Box(
            Modifier.fillMaxWidth()
                .heightIn(min = minHead)
                .onSizeChanged { cut = with(density) { it.height.toDp() } }
                .padding(horizontal = 20.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            head()
        }
        Dashes(Modifier.padding(horizontal = 16.dp))
        body()
    }
}

/** Two texts at the ends of a row, or one below the other when large text does not fit. */
@Composable
fun Ends(modifier: Modifier = Modifier, content: @Composable FlowRowScope.() -> Unit) =
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
        content = content,
    )

/** Saves a flight or, once it is in Trips, opens it there. */
@Composable
fun SaveButton(
    m: AppModel,
    kept: SavedFlight?,
    label: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    save: () -> Unit,
) =
    when {
        kept != null ->
            QuietButton(Strings[R.string.open_in_trips, kept.number], modifier, Ico.ticket) {
                m.openFlight(kept)
            }
        primary -> MainButton(label, modifier, onClick = save)
        else -> QuietButton(label, modifier, onClick = save)
    }

@Composable
fun FlightTicket(m: AppModel, f: SavedFlight, now: Instant) {
    val a = m.dir.airport(f.from) ?: return
    val b = m.dir.airport(f.to) ?: return
    Ticket(
        88.dp,
        { m.openFlight(f) },
        head = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.iata, style = Type.code)
                    Text(
                        a.cityName,
                        style = Type.small,
                        color = Hue.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Dashes(Modifier.width(28.dp))
                        Icon(Ico.plane, null, Modifier.size(22.dp).rotate(90f), tint = Hue.sky)
                        Dashes(Modifier.width(28.dp))
                    }
                    Text(
                        "${Geo.distanceKm(a.pos, b.pos).grouped()} km",
                        style = Type.small,
                        color = Hue.muted,
                    )
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text(b.iata, style = Type.code)
                    Text(
                        b.cityName,
                        style = Type.small,
                        color = Hue.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
    ) {
        Ends(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            Column {
                Text(
                    countdown(f, now),
                    style = Type.strong,
                )
                Text(
                    "${f.number}, ${f.localDate.short()}" +
                        (f.departs?.let { ", ${it.clock(a.zone)}" } ?: ""),
                    style = Type.small,
                    color = Hue.muted,
                )
            }
            Tag(statusText(f), statusColor(f))
        }
    }
}

@Composable
fun TripsScreen(m: AppModel) {
    val saved by m.store.data.collectAsStateWithLifecycle()
    val now = rememberNow()
    val next =
        saved.flights
            .filter { !it.isPast(now) }
            .sortedBy {
                it.departs ?: it.localDate.atStartOfDay(ZoneId.systemDefault()).toInstant()
            }
    Screen(Strings[R.string.tab_trips]) {
        if (!m.ready) item { Working(Strings[R.string.preparing]) }
        else if (next.isEmpty())
            item {
                Panel {
                    Text(Strings[R.string.trips_empty_title], style = Type.title)
                    Text(
                        Strings[R.string.trips_empty_body],
                        style = Type.body,
                        color = Hue.muted,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MainButton(Strings[R.string.search_trip]) { m.open(Page.Search) }
                    }
                }
            }
        if (m.ready) {
            items(next, key = { it.id }) { FlightTicket(m, it, now) }
            item { AddByNumber(m) }
        }
    }
}

@Composable
private fun AddByNumber(m: AppModel) {
    var number by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(java.time.LocalDate.now()) }
    var busy by remember { mutableStateOf(false) }
    Panel(icon = Ico.ticket, title = Strings[R.string.add_by_number]) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Input(
                number,
                { number = it.uppercase() },
                Strings[R.string.flight_number_hint],
                Modifier.weight(1f),
            )
            DateButton(date, Strings[R.string.flight_date], Modifier.weight(.8f)) { date = it }
        }
        MainButton(
            if (busy) Strings[R.string.finding_flight] else Strings[R.string.add_flight],
            Modifier.fillMaxWidth(),
            number.isNotBlank() && !busy,
        ) {
            busy = true
            m.addByNumber(number, date) { ok ->
                busy = false
                if (ok) number = ""
            }
        }
    }
}

@Composable
fun LogbookScreen(m: AppModel) {
    val saved by m.store.data.collectAsStateWithLifecycle()
    val now = rememberNow()
    val past =
        saved.flights
            .filter { it.isPast(now) && it.status != "Canceled" }
            .sortedByDescending { it.date }
    val legs = past.mapNotNull { f ->
        val a = m.dir.airport(f.from)
        val b = m.dir.airport(f.to)
        if (a != null && b != null) Triple(f, a, b) else null
    }
    Screen(Strings[R.string.tab_logbook]) {
        if (legs.isEmpty())
            item {
                Panel {
                    Text(Strings[R.string.logbook_empty_title], style = Type.title)
                    Text(
                        Strings[R.string.logbook_empty_body],
                        style = Type.body,
                        color = Hue.muted,
                    )
                }
            }
        else {
            item {
                val km = legs.sumOf { Geo.distanceKm(it.second.pos, it.third.pos) }
                val min = legs.sumOf { (f, a, b) ->
                    AppModel.minutes(f) ?: AppModel.estimateMinutes(a, b)
                }
                val ports = legs.flatMap { listOf(it.second, it.third) }.distinct()
                Panel(icon = Ico.book, title = Strings[R.string.so_far]) {
                    Text("${km.grouped()} km", style = Type.hero)
                    Text(
                        Strings[
                            R.string.earth_laps, String.format(Strings.locale, "%.1f", km / 40075)],
                        style = Type.body,
                        color = Hue.muted,
                    )
                    Facts(
                        4,
                        Strings[R.string.flights] to "${legs.size}",
                        Strings[R.string.time_in_air] to "${min / 60} h",
                        Strings[R.string.airports] to "${ports.size}",
                        Strings[R.string.countries] to
                            "${ports.map { it.country }.distinct().size}",
                    )
                    if (legs.any { AppModel.minutes(it.first) == null })
                        Note(Strings[R.string.air_time_estimated])
                }
            }
            item {
                Panel(icon = Ico.chart, title = Strings[R.string.most_frequent]) {
                    fun top(l: List<String>) =
                        l.filter { it.isNotBlank() }
                            .groupingBy { it }
                            .eachCount()
                            .maxByOrNull { it.value }
                            ?.let { "${it.key} (${it.value})" } ?: Strings[R.string.no_data]
                    Fact(Strings[R.string.airline], top(legs.map { it.first.airlineName }))
                    Fact(
                        Strings[R.string.route],
                        top(
                            legs.map {
                                listOf(it.second.iata, it.third.iata).sorted().joinToString("–")
                            }
                        ),
                    )
                    Fact(
                        Strings[R.string.aircraft],
                        top(
                            legs.map {
                                pt.rasto.app.domain.Cabin.of(it.first.aircraftType)?.name.orEmpty()
                            }
                        ),
                    )
                }
            }
            items(legs, key = { it.first.id }) { FlightTicket(m, it.first, now) }
        }
    }
}

@Composable
fun Input(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    secret: Boolean = false,
    lines: Int = 1,
) =
    OutlinedTextField(
        value,
        onChange,
        modifier.fillMaxWidth(),
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = lines == 1,
        minLines = lines,
        shape = Glass.field,
        visualTransformation =
            if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation()
            else androidx.compose.ui.text.input.VisualTransformation.None,
        colors =
            OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = Hue.ink.copy(alpha = .20f),
                focusedContainerColor = Hue.ink.copy(alpha = .32f),
                unfocusedBorderColor = Hue.muted.copy(alpha = .38f),
                unfocusedLabelColor = Hue.muted,
                focusedLabelColor = Hue.amber,
            ),
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateButton(
    date: java.time.LocalDate?,
    label: String,
    modifier: Modifier = Modifier,
    empty: String = Strings[R.string.pick],
    min: java.time.LocalDate? = null,
    onPick: (java.time.LocalDate) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Column(
        modifier
            .field()
            .clickable { open = true }
            .heightIn(min = 56.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(label, style = Type.small, color = Hue.muted)
        Text(date?.short() ?: empty, style = Type.strong)
    }
    if (open) {
        val s =
            rememberDatePickerState(
                (date ?: min ?: java.time.LocalDate.now()).toEpochDay() * 86_400_000L,
                selectableDates =
                    object : SelectableDates {
                        override fun isSelectableDate(utcTimeMillis: Long) =
                            min == null || utcTimeMillis / 86_400_000L >= min.toEpochDay()
                    },
            )
        DatePickerDialog(
            { open = false },
            {
                TextButton({
                    s.selectedDateMillis?.let {
                        onPick(java.time.LocalDate.ofEpochDay(it / 86_400_000L))
                    }
                    open = false
                }) {
                    Text(Strings[R.string.pick])
                }
            },
            dismissButton = { TextButton({ open = false }) { Text(Strings[R.string.cancel]) } },
        ) {
            DatePicker(s, showModeToggle = false)
        }
    }
}
