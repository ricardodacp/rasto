package pt.rasto.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import pt.rasto.app.R
import pt.rasto.app.Strings
import pt.rasto.app.data.*

private enum class Sort(@StringRes val label: Int) {
    PRICE(R.string.sort_price),
    TIME(R.string.sort_duration),
    LEAVE(R.string.sort_departure),
}

@Composable
fun SearchScreen(m: AppModel) {
    var picking by remember(LocalTabTaps.current) { mutableStateOf<String?>(null) }
    val f = m.form
    val saved by m.store.data.collectAsStateWithLifecycle()
    var sort by remember { mutableStateOf(Sort.PRICE) }
    val context = LocalContext.current
    picking?.let { side ->
        PlacePicker(
            m,
            if (side == "from") Strings[R.string.from_question] else Strings[R.string.to_question],
            { picking = null },
        ) { p ->
            m.form = if (side == "from") m.form.copy(from = p) else m.form.copy(to = p)
            picking = null
        }
        return
    }
    Screen(Strings[R.string.search_trip], if (m.stack.size > 1) ({ m.back() }) else null) {
        item {
            Panel {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PlaceField(Strings[R.string.search_from], f.from) { picking = "from" }
                        PlaceField(Strings[R.string.search_to], f.to) { picking = "to" }
                    }
                    RoundButton(Ico.swap, Strings[R.string.swap_places]) {
                        m.form = f.copy(from = f.to, to = f.from)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateButton(
                        f.out,
                        Strings[R.string.outbound],
                        Modifier.weight(1f),
                        min = LocalDate.now(),
                    ) { d ->
                        m.form = f.copy(out = d, back = f.back?.takeIf { it >= d })
                    }
                    DateButton(
                        f.back,
                        Strings[R.string.inbound],
                        Modifier.weight(1f),
                        Strings[R.string.one_way],
                        f.out,
                    ) { d ->
                        m.form = f.copy(back = d)
                    }
                }
                val adults: @Composable (Modifier) -> Unit = { size ->
                    Adults(f.adults, size) { m.form = f.copy(adults = it) }
                }
                val cabin: @Composable (Modifier) -> Unit = { size ->
                    CabinField(f.cabin, size) { m.form = f.copy(cabin = it) }
                }
                // Half a row has no room for large text and the two buttons.
                if (LocalDensity.current.fontScale >= 1.3f) {
                    adults(Modifier.fillMaxWidth())
                    cabin(Modifier.fillMaxWidth())
                } else
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        adults(Modifier.weight(1f))
                        cabin(Modifier.weight(1f))
                    }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(Strings[R.string.direct_only], f.direct) {
                        m.form = f.copy(direct = !f.direct)
                    }
                    if (f.back != null)
                        Chip(Strings[R.string.one_way], false) { m.form = f.copy(back = null) }
                }
                MainButton(
                    Strings[R.string.search],
                    Modifier.fillMaxWidth(),
                    f.from != null && f.to != null && f.from.code != f.to.code,
                ) {
                    m.search()
                }
            }
        }
        if (m.known is Load.Idle || f.from == null || f.to == null) return@Screen

        if (m.hasKey(AppModel.DUFFEL)) {
            item { Section(Strings[R.string.prices], Strings[R.string.prices_subtitle]) }
            when (val p = m.priced) {
                is Load.Ok -> {
                    if (p.value.isEmpty())
                        item {
                            Panel {
                                Text(Strings[R.string.no_seats], style = Type.body)
                            }
                        }
                    else {
                        if (p.value.any { !it.live })
                            item {
                                Panel {
                                    Text(
                                        Strings[R.string.test_prices],
                                        style = Type.strong,
                                        color = Hue.warn,
                                    )
                                    Note(Strings[R.string.test_prices_note])
                                }
                            }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Sort.entries.forEach { s ->
                                    Chip(Strings[s.label], sort == s) { sort = s }
                                }
                            }
                        }
                        val l =
                            when (sort) {
                                Sort.PRICE -> p.value.sortedBy { it.amount }
                                Sort.TIME -> p.value.sortedBy { o -> o.slices.sumOf { it.minutes } }
                                Sort.LEAVE -> p.value.sortedBy { it.slices[0].segments[0].departs }
                            }
                        items(l.take(60), key = { it.id }) { FareCard(m, it) }
                    }
                }
                else -> item { Panel { LoadView(p, Strings[R.string.asking_prices], m) {} } }
            }
        }

        if (m.hasKey(AppModel.AERO)) {
            item { Section(Strings[R.string.direct_on_date], f.out.long()) }
            item {
                Panel {
                    when (val t = m.timed) {
                        Load.Idle -> {
                            Text(
                                Strings[R.string.boards_help],
                                style = Type.body,
                                color = Hue.muted,
                            )
                            QuietButton(
                                Strings[R.string.see_times, f.from.airports.size * 4],
                                icon = Ico.clock,
                            ) {
                                m.searchTimes()
                            }
                        }
                        else ->
                            LoadView(t, Strings[R.string.reading_boards], m) { l ->
                                if (l.isEmpty())
                                    Text(
                                        Strings[R.string.no_direct_published],
                                        style = Type.body,
                                    )
                                l.forEach { i ->
                                    val a = i.dep.airport
                                    val b = i.arr.airport
                                    if (a != null && b != null)
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    "${i.dep.scheduled.clock(a.zone)} – ${i.arr.scheduled.clock(b.zone)}",
                                                    style = Type.mono,
                                                )
                                                Text(
                                                    "${i.number}, ${i.airline?.name ?: ""}, ${a.iata}–${b.iata}",
                                                    style = Type.small,
                                                    color = Hue.muted,
                                                )
                                            }
                                            val kept = saved.flights.same(i.number, f.out, a.icao)
                                            if (kept != null)
                                                TextButton({ m.openFlight(kept) }) {
                                                    Text(Strings[R.string.open])
                                                }
                                            else
                                                TextButton({ m.saveInfo(i, f.out) }) {
                                                    Text(Strings[R.string.save])
                                                }
                                        }
                                }
                            }
                    }
                }
            }
        }

        item { Section(Strings[R.string.who_flies], Strings[R.string.who_flies_subtitle]) }
        when (val k = m.known) {
            is Load.Ok ->
                if (k.value.isEmpty())
                    item {
                        Panel {
                            Text(
                                Strings[R.string.no_known_direct],
                                style = Type.body,
                            )
                        }
                    }
                else
                    items(
                        k.value.groupBy { it.airline.icao }.values.toList(),
                        key = { it.first().airline.icao },
                    ) { l ->
                        KnownCard(m, l)
                    }
            else -> item { Panel { LoadView(k, Strings[R.string.finding_routes], m) {} } }
        }
        if (m.viaRoutes.isNotEmpty()) {
            item { Section(Strings[R.string.one_stop], Strings[R.string.one_stop_subtitle]) }
            items(m.viaRoutes, key = { it.via.icao }) { c ->
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.via.iata, style = Type.code)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.via.cityName, style = Type.strong)
                            Text(
                                Strings[R.string.km_total, c.km.grouped()],
                                style = Type.small,
                                color = Hue.muted,
                            )
                        }
                    }
                    Note(
                        if (c.same.isNotEmpty())
                            Strings[R.string.same_airline, c.same.take(4).joinToString { it.name }]
                        else
                            Strings[
                                R.string.change_airline,
                                c.first.take(2).joinToString { it.name },
                                c.second.take(2).joinToString { it.name }]
                    )
                }
            }
        }
        val fares = m.hasKey(AppModel.DUFFEL)
        val times = m.hasKey(AppModel.AERO)
        if (!fares || !times)
            item {
                Panel(icon = Ico.gear, title = Strings[R.string.more_with_key]) {
                    if (!fares) Note(Strings[R.string.prices_need_key])
                    if (!times) Note(Strings[R.string.times_need_key])
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        QuietButton(Strings[R.string.add_key]) { m.open(Page.Sources) }
                        if (!fares)
                            QuietButton(Strings[R.string.open_google_flights]) {
                                context.startActivity(Intent(Intent.ACTION_VIEW, googleFlights(f)))
                            }
                    }
                }
            }
    }
}

/** Carries only the airport codes and the dates. */
private fun googleFlights(f: SearchForm): Uri =
    Uri.Builder()
        .scheme("https")
        .authority("www.google.com")
        .path("travel/flights")
        .appendQueryParameter(
            "q",
            "Flights from ${f.from!!.airports[0].iata} to ${f.to!!.airports[0].iata} on ${f.out}" +
                (f.back?.let { " through $it" } ?: " one way"),
        )
        .build()

@Composable
private fun Section(t: String, s: String) =
    Column(Modifier.padding(top = 10.dp, start = 2.dp)) {
        Text(t, Modifier.semantics { heading() }, style = Type.title)
        Text(s, style = Type.small, color = Hue.muted)
    }

@Composable
private fun Adults(n: Int, modifier: Modifier, set: (Int) -> Unit) =
    Row(
        modifier.field().heightIn(min = 60.dp).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val spoken = Strings.plural(R.plurals.adults, n, n)
        Column(
            Modifier.weight(1f).clearAndSetSemantics {
                contentDescription = spoken
                liveRegion = LiveRegionMode.Polite
            }
        ) {
            Text(Strings[R.string.adults_label], style = Type.small, color = Hue.muted)
            Text("$n", style = Type.strong)
        }
        RoundButton(Ico.minus, Strings[R.string.fewer_adults], grouped = true, enabled = n > 1) {
            set(n - 1)
        }
        RoundButton(Ico.plus, Strings[R.string.more_adults], grouped = true, enabled = n < 6) {
            set(n + 1)
        }
    }

@Composable
private fun CabinField(cabin: String, modifier: Modifier, set: (String) -> Unit) {
    val names =
        listOf(
            "economy" to Strings[R.string.cabin_economy],
            "premium_economy" to Strings[R.string.cabin_premium],
            "business" to Strings[R.string.cabin_business],
            "first" to Strings[R.string.cabin_first],
        )
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Column(
            Modifier.fillMaxWidth()
                .field()
                .clickable(role = Role.DropdownList) { open = true }
                .heightIn(min = 60.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(Strings[R.string.cabin], style = Type.small, color = Hue.muted)
            Text(names.first { it.first == cabin }.second, style = Type.strong)
        }
        DropdownMenu(open, { open = false }, shape = Glass.field) {
            names.forEach { (k, name) ->
                DropdownMenuItem(
                    { Text(name) },
                    {
                        open = false
                        set(k)
                    },
                )
            }
        }
    }
}

@Composable
fun Chip(text: String, on: Boolean, onClick: () -> Unit) =
    FilterChip(
        on,
        onClick,
        { Text(text, style = Type.small) },
        modifier = Modifier.heightIn(min = 40.dp),
        shape = androidx.compose.foundation.shape.CircleShape,
        colors =
            FilterChipDefaults.filterChipColors(
                containerColor = Hue.raised,
                labelColor = Hue.text,
                selectedContainerColor = Hue.amber,
                selectedLabelColor = Hue.onAmber,
            ),
        border = null,
    )

@Composable
private fun PlaceField(label: String, p: Place?, onClick: () -> Unit) =
    Row(
        Modifier.fillMaxWidth()
            .field()
            .clickable(onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = Type.small, color = Hue.muted)
            Text(
                p?.label ?: Strings[R.string.pick_city],
                style = Type.strong,
                color = if (p == null) Hue.muted else Hue.text,
            )
        }
        if (p != null)
            Text(
                if (p.airports.size > 3) Strings[R.string.airport_count, p.airports.size]
                else p.code,
                style = Type.mono,
                color = Hue.amber,
            )
    }

@Composable
fun PlacePicker(m: AppModel, title: String, onClose: () -> Unit, onPick: (Place) -> Unit) {
    BackHandler(LocalPanelShown.current, onClose)
    val saved by m.store.data.collectAsStateWithLifecycle()
    var q by remember { mutableStateOf("") }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.requestFocus() }
    val recent by
        produceState(emptyList<Place>(), saved.recent) {
            value =
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    saved.recent.mapNotNull(m.dir::recall)
                }
        }
    val hits by
        produceState(emptyList<Place>(), q) {
            value =
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    m.dir.search(q)
                }
        }
    Column {
        Header(title, "", onClose)
        Input(
            q,
            { q = it },
            Strings[R.string.place_hint],
            Modifier.padding(horizontal = 16.dp).focusRequester(field),
        )
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            if (q.length > 1 && hits.isEmpty()) item { Note(Strings[R.string.place_not_found, q]) }
            if (q.isBlank() && recent.isNotEmpty())
                item {
                    Text(
                        Strings[R.string.recent_places],
                        Modifier.padding(horizontal = 6.dp).semantics { heading() },
                        style = Type.small,
                        color = Hue.muted,
                    )
                }
            items(if (q.isBlank()) recent else hits) { p ->
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            m.remember(p)
                            onPick(p)
                        }
                        .padding(vertical = 12.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(p.label, style = Type.strong)
                        Text(
                            p.detail,
                            style = Type.small,
                            color = Hue.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        if (p.airports.size > 1) Strings[R.string.airport_count, p.airports.size]
                        else p.code,
                        style = Type.mono,
                        color = Hue.amber,
                    )
                }
            }
        }
    }
}

@Composable
private fun FareCard(m: AppModel, o: Fare) = Panel {
    val saved by m.store.data.collectAsStateWithLifecycle()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            money(o.amount, o.currency),
            style = Type.title,
            modifier = Modifier.weight(1f),
        )
        Text(o.seller, style = Type.small, color = Hue.muted)
    }
    o.slices.forEach { s ->
        val a = s.segments.first()
        val b = s.segments.last()
        val extra =
            java.time.temporal.ChronoUnit.DAYS.between(
                a.departs.toLocalDate(),
                b.arrives.toLocalDate(),
            )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${a.departs.clock()} – ${b.arrives.clock()}" +
                        if (extra > 0) " +$extra" else "",
                    style = Type.mono,
                )
                Text(
                    "${a.fromIata}–${b.toIata}, ${a.departs.toLocalDate().short()}",
                    style = Type.small,
                    color = Hue.muted,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(s.minutes.asDuration(), style = Type.body)
                Text(
                    if (s.stops == 0) Strings[R.string.direct]
                    else Strings[R.string.via, s.segments.dropLast(1).joinToString { it.toIata }],
                    style = Type.small,
                    color = Hue.muted,
                )
            }
        }
        Note(
            s.segments.joinToString("; ") { g ->
                "${g.carrier.iata} ${g.number}" +
                    if (g.operatedBy.isNotBlank() && g.operatedBy != g.carrier.name)
                        Strings[R.string.operated_by, g.operatedBy]
                    else ""
            }
        )
    }
    val first = o.slices[0].segments[0]
    SaveButton(
        m,
        saved.flights.same(
            "${first.carrier.iata} ${first.number}",
            first.departs.toLocalDate(),
            first.from?.icao,
        ),
        Strings[R.string.save_to_trips],
        Modifier.fillMaxWidth(),
    ) {
        m.saveFare(o)
    }
}

/** An airline and its flight numbers on each pair of airports. */
@Composable
private fun KnownCard(m: AppModel, routes: List<KnownRoute>) = Panel {
    val saved by m.store.data.collectAsStateWithLifecycle()
    val date = m.form.out
    var picked by remember { mutableStateOf<Pair<KnownRoute, String>?>(null) }
    Text(routes.first().airline.name, style = Type.strong)
    routes.forEach { r ->
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                Strings[
                    R.string.route_duration,
                    r.from.iata,
                    r.to.iata,
                    AppModel.estimateMinutes(r.from, r.to).asDuration()],
                style = Type.small,
                color = Hue.muted,
            )
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                r.numbers.take(8).forEach { n ->
                    val number = "${r.airline.iata.ifBlank { r.airline.icao }} $n"
                    val on = picked == r to number
                    Chip(number, on) { picked = if (on) null else r to number }
                }
            }
            picked
                ?.takeIf { it.first == r }
                ?.let { (_, number) ->
                    // At the end of the panel the button would open under the bar, and the message
                    // that follows would cover it.
                    val view = remember { BringIntoViewRequester() }
                    val room = with(LocalDensity.current) { 140.dp.toPx() }
                    LaunchedEffect(number) { view.bringIntoView(Rect(0f, 0f, 1f, room)) }
                    SaveButton(
                        m,
                        saved.flights.same(number, date, r.from.icao),
                        Strings[R.string.save_number_on, number, date.short()],
                        Modifier.bringIntoViewRequester(view)
                            .padding(top = 2.dp, bottom = 12.dp)
                            .fillMaxWidth(),
                        primary = true,
                    ) {
                        m.saveKnown(r, number, date)
                    }
                }
        }
    }
}
