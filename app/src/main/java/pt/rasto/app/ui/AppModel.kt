package pt.rasto.app.ui

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlinx.coroutines.*
import pt.rasto.app.R
import pt.rasto.app.RastoApp
import pt.rasto.app.Strings
import pt.rasto.app.data.*
import pt.rasto.app.domain.*

sealed interface Page {
    data object Trips : Page

    data object Explore : Page

    data object Logbook : Page

    data object Search : Page

    data object Sources : Page

    data object Filters : Page

    data class Flight(val id: String) : Page

    data class Aircraft(val hex: String) : Page

    data class AirportInfo(val icao: String) : Page
}

sealed interface Load<out T> {
    data object Idle : Load<Nothing>

    data object Busy : Load<Nothing>

    data class Ok<T>(val value: T) : Load<T>

    data class Fail(val message: String, val needsKey: Boolean = false) : Load<Nothing>
}

val <T> Load<T>.value: T?
    get() = (this as? Load.Ok<T>)?.value

data class View(val center: LatLon, val bounds: Bounds, val zoom: Double)

data class Aim(
    val points: List<LatLon>,
    val zoom: Double? = null,
    val id: String = UUID.randomUUID().toString(),
)

data class SearchForm(
    val from: Place? = null,
    val to: Place? = null,
    val out: LocalDate = LocalDate.now().plusDays(14),
    val back: LocalDate? = null,
    val adults: Int = 1,
    val cabin: String = "economy",
    val direct: Boolean = false,
)

class FlightExtras {
    var turbulence by mutableStateOf<Load<TurbulenceForecast?>>(Load.Idle)
    var punctuality by mutableStateOf<Load<Punctuality?>>(Load.Idle)
    var plane by mutableStateOf<Load<LiveAircraft?>>(Load.Idle)
    var legs by mutableStateOf<Load<List<FlightInfo>>>(Load.Idle)
    var info by mutableStateOf<Load<AircraftInfo?>>(Load.Idle)
    var metars by mutableStateOf<Load<Map<String, Metar>>>(Load.Idle)
    var refresh by mutableStateOf<Load<Unit>>(Load.Idle)

    /** The registry's answer, unless the airline has changed the aircraft since. */
    fun infoFor(f: SavedFlight): AircraftInfo? =
        info.value?.takeIf { f.reg != null && plain(it.reg) == plain(f.reg) }

    /** What the assigned aircraft is or, until then, the type announced or chosen by hand. */
    fun typeOf(f: SavedFlight): String? {
        val registered = infoFor(f)?.icaoType
        return registered?.takeIf { Airframe.name(it) != null } ?: f.aircraftType ?: registered
    }

    private fun plain(reg: String) = reg.filter(Char::isLetterOrDigit).uppercase()
}

class AppModel(app: Application) : AndroidViewModel(app) {
    private val core = (app as RastoApp).core
    val dir = core.dir
    val liveries = core.liveries
    val store = core.store
    private val live = core.live
    private val weather = core.weather
    private val schedules = core.schedules
    private val fares = core.fares

    var stack by mutableStateOf(listOf<Page>(Page.Trips))
        private set

    val page
        get() = stack.last()

    var ready by mutableStateOf(false)
        private set

    var toast by mutableStateOf<String?>(null)

    var view by mutableStateOf<View?>(null)
    var aim by mutableStateOf<Aim?>(null)
    var traffic by mutableStateOf<LiveResult?>(null)
        private set

    var trafficError by mutableStateOf<String?>(null)
        private set

    var radar by mutableStateOf<String?>(null)
        private set

    var night by mutableStateOf(true)
    var sigmets by mutableStateOf<List<Sigmet>>(emptyList())
        private set

    var trail by mutableStateOf<Trail?>(null)
        private set

    var selected by mutableStateOf<LiveAircraft?>(null)
        private set

    var selectedRoute by mutableStateOf<Load<CallsignRoute?>>(Load.Idle)
        private set

    var selectedInfo by mutableStateOf<Load<AircraftInfo?>>(Load.Idle)
        private set

    var statuses by mutableStateOf<Load<List<AirportStatus>>>(Load.Idle)
        private set

    var emergencies by mutableStateOf<List<LiveAircraft>>(emptyList())
        private set

    var airborne by mutableStateOf<Load<List<Pair<Airline, Int>>>>(Load.Idle)
        private set

    private var currentForm by mutableStateOf(SearchForm())
    var form: SearchForm
        get() = currentForm
        set(value) {
            if (value == currentForm) return
            currentForm = value
            resetSearch()
        }

    var known by mutableStateOf<Load<List<KnownRoute>>>(Load.Idle)
        private set

    var viaRoutes by mutableStateOf<List<Connection>>(emptyList())
        private set

    var timed by mutableStateOf<Load<List<FlightInfo>>>(Load.Idle)
        private set

    var priced by mutableStateOf<Load<List<Fare>>>(Load.Idle)
        private set

    var airportMetar by mutableStateOf<Load<Metar?>>(Load.Idle)
        private set

    var airportTaf by mutableStateOf<String?>(null)
        private set

    var departures by mutableStateOf<Load<List<FlightInfo>>>(Load.Idle)
        private set

    var arrivals by mutableStateOf<Load<List<FlightInfo>>>(Load.Idle)
        private set

    var destinations by mutableStateOf<List<Pair<Airport, List<Airline>>>>(emptyList())
        private set

    private val extras = HashMap<String, FlightExtras>()

    fun extras(id: String) = extras.getOrPut(id) { FlightExtras() }

    private var trafficJob: Job? = null
    private var requestedView: View? = null
    var visible = true
        set(value) {
            if (field == value) return
            field = value
            if (value) view?.let { startTraffic(it, 0) } else trafficJob?.cancel()
        }

    private var searchJob: Job? = null
    private var timesJob: Job? = null
    private var faresJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.Default) {
            dir.airports
            dir.airlines
            withContext(Dispatchers.Main) { ready = true }
        }
    }

    // --- navigation ---
    fun tab(p: Page) {
        stack = listOf(p)
        leave()
    }

    var panelRequest by mutableIntStateOf(0)
        private set

    fun open(p: Page) {
        if (page == p) {
            panelRequest++
            return
        }
        // Each live detail screen has a single data set. Never return to an old
        // airport or aircraft with the details of the one selected afterwards.
        stack =
            when (p) {
                is Page.Aircraft -> stack.filterNot { it is Page.Aircraft }
                is Page.AirportInfo -> stack.filterNot { it is Page.AirportInfo }
                else -> stack
            } + p
    }

    fun back(): Boolean {
        if (stack.size < 2) return false
        stack = stack.dropLast(1)
        leave()
        return true
    }

    private fun leave() {
        if (stack.none { it is Page.Aircraft }) {
            selected = null
            trail = null
        }
    }

    fun hasKey(name: String) = store.data.value.secrets.containsKey(name)

    private fun <T> load(
        source: String,
        set: (Load<T>) -> Unit,
        scope: CoroutineScope = viewModelScope,
        block: suspend () -> T,
    ): Job {
        set(Load.Busy)
        return scope.launch {
            set(
                try {
                    Load.Ok(block())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: MissingKey) {
                    Load.Fail(Strings[R.string.needs_key, e.service], true)
                } catch (e: ApiError) {
                    Load.Fail(e.friendly(source), e.code == 401 || e.code == 403)
                } catch (e: Exception) {
                    Load.Fail(e.friendly(source))
                }
            )
        }
    }

    // --- radar ---
    fun moved(v: View) {
        view = v
        val last = requestedView
        if (
            visible &&
                (last == null ||
                    Geo.distanceKm(last.center, v.center) > 60 ||
                    kotlin.math.abs(last.zoom - v.zoom) > .8)
        ) {
            startTraffic(v, 300)
        }
    }

    // One poller for both camera changes and periodic updates. A superseded
    // request cannot overwrite the result for a more recent viewport.
    private fun startTraffic(initial: View, waitMs: Long) {
        trafficJob?.cancel()
        requestedView = initial
        trafficJob = viewModelScope.launch {
            delay(waitMs)
            while (isActive && visible) {
                val current = view ?: break
                requestedView = current
                pollTraffic(current)
                delay(if (traffic?.wide != false) 20_000 else 7_000)
            }
        }
    }

    private suspend fun pollTraffic(v: View) {
        try {
            val r = withContext(Dispatchers.Default) { live.inView(v.center, v.bounds) }
            traffic = r
            trafficError = null
            selected?.let { s ->
                val fresh =
                    if (r.wide) runCatching { live.byHex(s.hex) }.getOrNull()
                    else r.aircraft.firstOrNull { it.hex == s.hex }
                if (fresh != null && selected?.hex == s.hex) {
                    selected = fresh
                    trail = trail?.let { t ->
                        if (t.points.last() != fresh.pos)
                            Trail(
                                Geo.unwrap(t.points + fresh.pos),
                                t.altitudesFt + (fresh.altFt ?: 0),
                            )
                        else t
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            trafficError = e.friendly("OpenSky")
        }
    }

    fun select(a: LiveAircraft) {
        if (page == Page.Aircraft(a.hex)) {
            panelRequest++
            return
        }
        selected = a
        trail = null
        open(Page.Aircraft(a.hex))
        load(
            "OpenSky",
            { l: Load<Trail?> -> if (selected?.hex == a.hex) l.value?.let { trail = it } },
        ) {
            live.trail(a.hex)
        }
        load("adsbdb", { if (selected?.hex == a.hex) selectedRoute = it }) {
            live.route(a.callsign)
        }
        load("adsbdb", { if (selected?.hex == a.hex) selectedInfo = it }) { live.aircraft(a.hex) }
    }

    fun toggleRadar() {
        if (radar != null) radar = null
        else
            load(
                "RainViewer",
                { l: Load<String?> ->
                    l.value?.let { radar = it }
                    if (l is Load.Fail) toast = l.message
                },
            ) {
                weather.radarTiles()
            }
    }

    fun toggleSigmets() {
        if (sigmets.isNotEmpty()) sigmets = emptyList()
        else
            load(
                "NOAA",
                { l: Load<List<Sigmet>> ->
                    l.value?.let {
                        sigmets = it
                        if (it.isEmpty()) toast = Strings[R.string.no_turbulence_warnings]
                    }
                    if (l is Load.Fail) toast = l.message
                },
            ) {
                weather.turbulenceSigmets()
            }
    }

    /** Finds an aircraft in the air by callsign, flight number or registration. */
    fun findLive(text: String) = viewModelScope.launch {
        val q = text.uppercase().filter { it.isLetterOrDigit() || it == '-' }
        try {
            val n = FlightNumber.parse(q)
            val icao = n?.let {
                if (it.airline.length == 3) it.compact
                else dir.airlineByIata(it.airline)?.let { a -> a.icao + it.number }
            }
            val hit =
                icao?.let { live.find("callsign", it) }
                    ?: live.find("reg", q)
                    ?: live.find("callsign", q.replace("-", ""))
            if (hit == null) toast = Strings[R.string.nothing_in_air, q]
            else {
                aim = Aim(listOf(hit.pos), 7.0)
                select(hit)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            toast = e.friendly("adsb.lol")
        }
    }

    // --- explore ---
    private var language = Strings.locale

    /** Renames what was kept as finished text: the chosen cities and the airport notices. */
    fun followLanguage() {
        if (language == Strings.locale) return
        language = Strings.locale
        form = form.copy(from = form.from?.let(dir::renamed), to = form.to?.let(dir::renamed))
        if (statuses !is Load.Idle) loadExplore(true)
    }

    fun loadExplore(force: Boolean = false) {
        if (!force && statuses !is Load.Idle && statuses !is Load.Fail) return
        load("NOAA / FAA", { statuses = it }) {
            withContext(Dispatchers.Default) { weather.airportStatuses() }
        }
        load("OpenSky", { airborne = it }) {
            withContext(Dispatchers.Default) {
                live
                    .world()
                    .aircraft
                    .filter { !it.onGround && it.callsign.length > 3 && it.callsign[3].isDigit() }
                    .groupingBy { it.callsign.take(3) }
                    .eachCount()
                    .mapNotNull { (k, v) -> dir.airline(k)?.let { it to v } }
                    .sortedByDescending { it.second }
                    .take(20)
            }
        }
        load("adsb.lol", { l: Load<List<LiveAircraft>> -> l.value?.let { emergencies = it } }) {
            listOf("7700", "7600", "7500")
                .flatMap { live.findAll("sqk", it) }
                .filter { !it.onGround }
        }
    }

    // --- trips ---
    private fun resetSearch() {
        searchJob?.cancel()
        timesJob?.cancel()
        faresJob?.cancel()
        known = Load.Idle
        viaRoutes = emptyList()
        timed = Load.Idle
        priced = Load.Idle
    }

    fun search() {
        val f = form
        val from = f.from ?: return
        val to = f.to ?: return
        resetSearch()
        searchJob = viewModelScope.launch {
            load(Strings[R.string.route_database], { known = it }, this) {
                withContext(Dispatchers.Default) { dir.direct(from.airports, to.airports) }
            }
            if (!f.direct) {
                runCatching { dir.connections(from.airports, to.airports) }
                    .onSuccess { viaRoutes = it }
            }
        }
        aim = Aim(listOf(from.airports[0].pos, to.airports[0].pos))
        if (hasKey(DUFFEL)) searchFares()
    }

    /** Runs on request, because each search spends 4 units per departure airport. */
    fun searchTimes() {
        val f = form
        timesJob?.cancel()
        timesJob =
            load("AeroDataBox", { if (form == f) timed = it }) {
                schedules.between(f.from!!.airports, f.to!!.airports, f.out)
            }
    }

    fun searchFares() {
        val f = form
        faresJob?.cancel()
        faresJob =
            load("Duffel", { if (form == f) priced = it }) {
                val pairs =
                    f.from!!
                        .airports
                        .sortedByDescending { it.size }
                        .take(3)
                        .flatMap { a ->
                            f.to!!.airports.sortedByDescending { it.size }.take(3).map { a to it }
                        }
                coroutineScope {
                    pairs
                        .map { (a, b) ->
                            async {
                                fares.search(
                                    a.iata,
                                    b.iata,
                                    f.out,
                                    f.back,
                                    f.adults,
                                    f.cabin,
                                    f.direct,
                                )
                            }
                        }
                        .awaitAll()
                }
                    .flatten()
                    .sortedBy { it.amount }
            }
    }

    fun save(f: SavedFlight) {
        store.put(f)
        toast = Strings[R.string.flight_saved, f.number]
        if (hasKey(AERO) && f.checkedAt == null) refresh(f)
    }

    fun saveInfo(i: FlightInfo, date: LocalDate) {
        val from = i.dep.airport ?: return
        val to = i.arr.airport ?: return
        save(
            SavedFlight(
                    UUID.randomUUID().toString(),
                    FlightNumber.parse(i.number)?.toString() ?: i.number,
                    from = from.icao,
                    to = to.icao,
                    date = date.toString(),
                )
                .merge(i)
        )
    }

    fun saveSlice(s: Slice, price: String?) =
        s.segments.forEach { g ->
            val a = g.from
            val b = g.to
            if (a != null && b != null)
                save(
                    SavedFlight(
                        UUID.randomUUID().toString(),
                        "${g.carrier.iata} ${g.number}",
                        g.carrier.iata,
                        g.carrier.name,
                        a.icao,
                        b.icao,
                        g.departs.toLocalDate().toString(),
                        g.departs.atZone(a.zone).toEpochSecond(),
                        g.arrives.atZone(b.zone).toEpochSecond(),
                        aircraftType = Cabin.typeFromModel(g.aircraft),
                        price = price,
                    )
                )
        }

    /**
     * Adds a flight by its number. With a key it brings the schedule; without one it uses the known
     * route and leaves the times empty.
     */
    fun addByNumber(text: String, date: LocalDate, done: (Boolean) -> Unit) =
        viewModelScope.launch {
            val n = FlightNumber.parse(text)
            if (n == null) {
                toast = Strings[R.string.invalid_flight_number]
                done(false)
                return@launch
            }
            try {
                if (hasKey(AERO))
                    schedules
                        .flight(n.compact, date)
                        .firstOrNull { it.dep.airport != null && it.arr.airport != null }
                        ?.let {
                            saveInfo(it, date)
                            done(true)
                            return@launch
                        }
                val r = live.route(n.compact)
                if (r?.from == null || r.to == null) {
                    toast = Strings[R.string.route_not_found, n]
                    done(false)
                    return@launch
                }
                save(
                    SavedFlight(
                        UUID.randomUUID().toString(),
                        r.iataNumber?.let { FlightNumber.parse(it)?.toString() } ?: n.toString(),
                        r.airline?.iata.orEmpty(),
                        r.airline?.name.orEmpty(),
                        r.from.icao,
                        r.to.icao,
                        date.toString(),
                    )
                )
                done(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast = e.friendly(if (hasKey(AERO)) "AeroDataBox" else "adsbdb")
                done(false)
            }
        }

    fun refresh(f: SavedFlight) =
        load("AeroDataBox", { extras(f.id).refresh = it }) {
            val i =
                schedules.flight(f.number, f.localDate).let { l ->
                    l.firstOrNull { it.dep.airport?.icao == f.from } ?: l.firstOrNull()
                } ?: throw ApiError(404, "")
            store.change(f.id) { it.merge(i) }
        }

    fun openFlight(f: SavedFlight) {
        open(Page.Flight(f.id))
        val a = dir.airport(f.from) ?: return
        val b = dir.airport(f.to) ?: return
        aim = Aim(Geo.greatCircle(a.pos, b.pos, 12))
        val x = extras(f.id)
        load("NOAA", { x.metars = it }) { weather.metars(listOf(f.from, f.to)) }
        loadTurbulence(f)
        val soon = f.localDate <= LocalDate.now().plusDays(1) && !f.isPast(Instant.now())
        if (soon && hasKey(AERO) && (f.checkedAt ?: 0) < Instant.now().epochSecond - 900)
            refresh(f).invokeOnCompletion {
                viewModelScope.launch {
                    val new = store.data.value.flights.firstOrNull { it.id == f.id }
                    new?.let(::loadTurbulence)
                    if (new?.reg != f.reg) new?.let(::loadAircraft)
                }
            }
        if (soon) locate(f)
        loadAircraft(f)
    }

    /** What the registry knows about the aircraft assigned to this flight. */
    private fun loadAircraft(f: SavedFlight) {
        val r = f.reg ?: return
        load("adsbdb", { extras(f.id).info = it }) { live.aircraft(r) }
    }

    fun loadTurbulence(f: SavedFlight) {
        val a = dir.airport(f.from) ?: return
        val b = dir.airport(f.to) ?: return
        val at = f.departs ?: return
        load("Open-Meteo", { extras(f.id).turbulence = it }) {
            weather.turbulence(a.pos, b.pos, at, minutes(f) ?: estimateMinutes(a, b))
        }
    }

    /**
     * Ticket times, in the local time of each airport. An arrival before the departure is on the
     * next day.
     */
    fun setTimes(f: SavedFlight, dep: java.time.LocalTime?, arr: java.time.LocalTime?) {
        val a = dir.airport(f.from) ?: return
        val b = dir.airport(f.to) ?: return
        val new = ticketTimes(f, a, b, dep, arr)
        store.change(f.id) { it.copy(depUtc = new.depUtc, arrUtc = new.arrUtc) }
        loadTurbulence(new)
    }

    /** Where this flight's aircraft is now: first by registration, then by callsign. */
    fun locate(f: SavedFlight) =
        load("adsb.lol", { extras(f.id).plane = it }) {
            val n = FlightNumber.parse(f.number)
            f.reg?.let { live.find("reg", it) }
                ?: f.callsign?.let { live.find("callsign", it) }
                ?: n?.let {
                    dir.airlineByIata(it.airline)?.let { a ->
                        live.find("callsign", a.icao + it.number)
                    }
                }
        }

    fun loadLegs(f: SavedFlight) {
        val r = f.reg ?: return
        load("AeroDataBox", { extras(f.id).legs = it }) { schedules.ofAircraft(r, f.localDate) }
    }

    fun loadPunctuality(f: SavedFlight) =
        load("AeroDataBox", { extras(f.id).punctuality = it }) {
            schedules.punctuality(f.number, f.to)
        }

    fun openAirport(a: Airport) {
        open(Page.AirportInfo(a.icao))
        aim = Aim(listOf(a.pos), 9.0)
        departures = Load.Idle
        arrivals = Load.Idle
        airportTaf = null
        destinations = emptyList()
        load("NOAA", { if (Page.AirportInfo(a.icao) in stack) airportMetar = it }) {
            weather.metars(listOf(a.icao))[a.icao]
        }
        viewModelScope.launch {
            val t = runCatching { weather.taf(a.icao) }.getOrNull()
            if (Page.AirportInfo(a.icao) in stack) airportTaf = t
        }
        viewModelScope.launch {
            val d = withContext(Dispatchers.Default) { dir.destinations(a) }
            if (Page.AirportInfo(a.icao) in stack) destinations = d
        }
    }

    fun loadBoard(a: Airport, dep: Boolean) =
        load(
            "AeroDataBox",
            {
                if (Page.AirportInfo(a.icao) in stack) {
                    if (dep) departures = it else arrivals = it
                }
            },
        ) {
            schedules.board(a, LocalDateTime.now(a.zone).minusHours(1), dep)
        }

    companion object {
        const val AERO = "aerodatabox"
        const val DUFFEL = "duffel"

        fun estimateMinutes(a: Airport, b: Airport) =
            (Geo.distanceKm(a.pos, b.pos) / 830 * 60 + 30).toInt()

        fun ticketTimes(
            f: SavedFlight,
            a: Airport,
            b: Airport,
            dep: java.time.LocalTime?,
            arr: java.time.LocalTime?,
        ): SavedFlight {
            val d = dep?.let { f.localDate.atTime(it).atZone(a.zone).toEpochSecond() } ?: f.depUtc
            val local =
                arr ?: f.arrUtc?.let { Instant.ofEpochSecond(it).atZone(b.zone).toLocalTime() }
            var r = local?.let { f.localDate.atTime(it).atZone(b.zone) }
            if (r != null && d != null && r.toEpochSecond() <= d) r = r.plusDays(1)
            return f.copy(depUtc = d, arrUtc = r?.toEpochSecond())
        }

        fun minutes(f: SavedFlight): Int? =
            if (f.departs != null && f.arrives != null)
                Duration.between(f.departs, f.arrives).toMinutes().toInt().takeIf { it > 0 }
            else null
    }
}
