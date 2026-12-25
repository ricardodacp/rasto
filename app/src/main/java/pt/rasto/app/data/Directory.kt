package pt.rasto.app.data

import java.io.InputStream
import java.text.Normalizer
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pt.rasto.app.R
import pt.rasto.app.Strings
import pt.rasto.app.domain.Geo

/** Airports, airlines and known routes, bundled with the app. */
class Directory(private val open: (String) -> InputStream) {
    /** A city by its names, served by [codes]; the first one is its main airport. */
    private class City(val codes: List<String>, val english: String, val portuguese: String) {
        val label
            get() = if (Strings.locale.language == "pt") portuguese else english

        fun isNamed(town: String) = english.equals(town, true) || portuguese.equals(town, true)
    }

    private val cities by lazy {
        lines("cities.tsv")
            .filterNot { it.startsWith("#") }
            .map { l -> l.split('\t').let { City(it[0].split(' '), it[1], it[2]) } }
    }

    /** The city's original name and the registered town, so that both can still be searched. */
    private val town = HashMap<String, String>()

    val airports: List<Airport> by lazy {
        lines("airports.tsv").map { l ->
            val c = l.split('\t')
            val city = cityOf(c[1], c[3])
            Airport(
                    c[0],
                    c[1],
                    c[2],
                    city?.english ?: c[3],
                    c[4],
                    c[5].toDouble(),
                    c[6].toDouble(),
                    c[7].toInt(),
                    c[8],
                    city?.portuguese ?: c[3],
                )
                .also { town[it.icao] = "${c[3]} ${c[9]}" }
        }
    }
    private val byIcao by lazy { airports.associateBy { it.icao } }
    private val byIata by lazy { airports.sortedBy { it.size }.associateBy { it.iata } }
    val airlines: List<Airline> by lazy {
        lines("airlines.tsv").map { it.split('\t').let { c -> Airline(c[0], c[1], c[2]) } }
    }
    private val airlineByIcao by lazy { airlines.associateBy { it.icao } }
    private val searchable by lazy {
        airports.map {
            it to
                fold(
                    listOf(
                            it.iata,
                            it.icao,
                            it.city,
                            it.cityPt,
                            town[it.icao].orEmpty(),
                            it.name,
                            country(it.country, Locale.ENGLISH),
                            country(it.country, PORTUGUESE),
                        )
                        .joinToString(" ")
                )
        }
    }

    private var routes: Map<String, List<String>>? = null
    private val lock = Mutex()

    private fun lines(name: String) =
        open(name).bufferedReader().useLines { it.filter(String::isNotBlank).toList() }

    fun airport(code: String?): Airport? =
        code?.uppercase()?.let { if (it.length == 4) byIcao[it] else byIata[it] }

    fun airline(code: String?): Airline? =
        code?.uppercase()?.let { c -> if (c.length == 3) airlineByIcao[c] else null }

    /**
     * Several airlines may have used the same IATA code; picks the one with the most known routes.
     */
    suspend fun airlineByIata(iata: String): Airline? {
        val options = airlines.filter { it.iata.equals(iata, true) }
        if (options.size <= 1) return options.firstOrNull()
        return withContext(Dispatchers.Default) {
            val all = routes().values
            options.maxByOrNull { o ->
                val code = "${o.icao}:"
                all.sumOf { lines -> lines.count { code in it } }
            }
        }
    }

    fun search(query: String, limit: Int = 30): List<Place> {
        val q = fold(query).trim()
        if (q.length < 2) return emptyList()
        val words = q.split(' ')
        val hits =
            searchable
                .filter { (_, text) -> words.all { w -> text.startsWith(w) || " $w" in text } }
                .map { it.first }
                .sortedWith(
                    compareByDescending<Airport> { it.iata.equals(q, true) }
                        .thenByDescending { startsWith(it, q) }
                        .thenByDescending { it.size }
                        .thenBy { it.cityName }
                )
        val metros =
            cities
                .filter { c -> listOf(c.english, c.portuguese).any { fold(it).startsWith(q) } }
                .map { it.label to it.codes.mapNotNull(::airport) }
                .filter { it.second.isNotEmpty() }
                .map { (name, l) ->
                    if (l.size == 1) place(l[0]).copy(label = name) else everyAirport(name, l)
                }
        val grouped = metros.flatMap { it.airports }.toSet()
        val towns =
            hits
                .filter { it !in grouped && it.city.isNotBlank() && startsWith(it, q) }
                .groupBy { it.city to it.country }
                .values
                .filter { it.size > 1 }
                .map { everyAirport(it[0].cityName, it) }
        return (metros.asSequence() + towns.asSequence() + hits.asSequence().map(::place))
            .distinctBy { it.code }
            .take(limit)
            .toList()
    }

    /** The same place, named in the language now on screen. */
    fun renamed(p: Place): Place =
        if (p.airports.size == 1) place(p.airports[0])
        else search(p.label).firstOrNull { it.code == p.code } ?: p

    /** A place chosen before, or null when its airports are no longer in the directory. */
    fun recall(r: RecentPlace): Place? {
        val l = r.icao.mapNotNull(::airport)
        return when (l.size) {
            0 -> null
            1 -> place(l[0])
            else -> renamed(everyAirport(r.label, l))
        }
    }

    private fun startsWith(a: Airport, q: String) =
        fold(a.city).startsWith(q) || fold(a.cityPt).startsWith(q)

    private fun everyAirport(name: String, l: List<Airport>) =
        Place(name, Strings[R.string.all_airports, country(l[0].country)], l)

    /** Brussels airport is in Zaventem, but people who travel go to Brussels. */
    private fun cityOf(iata: String, town: String): City? =
        cities.firstOrNull { it.codes[0] == iata }
            ?: cities.firstOrNull { iata in it.codes && it.isNamed(town) }

    fun place(a: Airport) = Place(a.cityName, "${a.name} · ${country(a.country)}", listOf(a))

    private suspend fun routes(): Map<String, List<String>> = lock.withLock {
        routes
            ?: withContext(Dispatchers.IO) {
                    GZIPInputStream(open("routes.bin")).bufferedReader().useLines { s ->
                        s.groupBy { it.substring(0, 4) }
                    }
                }
                .also { routes = it }
    }

    private fun parse(line: String): Triple<Airport, Airport, List<Pair<Airline, List<Int>>>>? {
        val c = line.split('\t')
        val a = byIcao[c[0]] ?: return null
        val b = byIcao[c[1]] ?: return null
        val by =
            c[2].split(';').mapNotNull { e ->
                airlineByIcao[e.substringBefore(':')]
                    ?.takeIf { it.icao !in CARGO }
                    ?.let { al -> al to e.substringAfter(':').split(',').map(String::toInt) }
            }
        return if (by.isEmpty()) null else Triple(a, b, by)
    }

    suspend fun direct(from: List<Airport>, to: List<Airport>): List<KnownRoute> {
        val dest = to.map { it.icao }.toSet()
        val all = routes()
        return from
            .flatMap { f -> all[f.icao].orEmpty().filter { it.substring(5, 9) in dest } }
            .mapNotNull(::parse)
            .flatMap { (a, b, l) -> l.map { (al, n) -> KnownRoute(a, b, al, n) } }
            .sortedByDescending { it.numbers.size }
    }

    suspend fun destinations(from: Airport): List<Pair<Airport, List<Airline>>> =
        routes()[from.icao]
            .orEmpty()
            .mapNotNull(::parse)
            .map { (_, b, l) -> b to l.map { it.first } }
            .sortedByDescending { it.second.size }

    /** Possible connections with a single stop and no exaggerated detours. */
    suspend fun connections(
        from: List<Airport>,
        to: List<Airport>,
        limit: Int = 12,
    ): List<Connection> =
        withContext(Dispatchers.Default) {
            val dest = to.map { it.icao }.toSet()
            val origin = from.map { it.icao }.toSet()
            val all = routes()
            val straight = from.minOf { f -> to.minOf { t -> Geo.distanceKm(f.pos, t.pos) } }
            from
                .flatMap { f ->
                    all[f.icao].orEmpty().mapNotNull { l1 ->
                        val via = byIcao[l1.substring(5, 9)] ?: return@mapNotNull null
                        if (via.icao in dest || via.icao in origin) return@mapNotNull null
                        val km =
                            Geo.distanceKm(f.pos, via.pos) +
                                to.minOf { Geo.distanceKm(via.pos, it.pos) }
                        if (km > straight * 1.45 + 350) return@mapNotNull null
                        val l2 =
                            all[via.icao]
                                .orEmpty()
                                .filter { it.substring(5, 9) in dest }
                                .ifEmpty {
                                    return@mapNotNull null
                                }
                        val first = parse(l1)?.third?.map { it.first } ?: return@mapNotNull null
                        val second =
                            l2.mapNotNull(::parse)
                                .flatMap { it.third }
                                .map { it.first }
                                .distinctBy { it.icao }
                                .ifEmpty {
                                    return@mapNotNull null
                                }
                        Connection(via, first, second, km)
                    }
                }
                .distinctBy { it.via.icao }
                .sortedWith(
                    compareByDescending<Connection> { it.same.size.coerceAtMost(3) }
                        .thenByDescending { it.via.size }
                        .thenBy { it.km }
                )
                .take(limit)
        }

    companion object {
        /** Cargo airlines: they show on the radar, but sell no trips. */
        private val CARGO =
            "FDX UPS BCS DHK DHL DHX DAE GEC CLX ICV GTI ABX ATN BOX CKS TAY ABR SQC CAO CKK MPH NPT SWN ICL AHK LCO KYE PAC WGN AJT CSS CYZ YZR HYT SRN MSX SOO CJT MNB RUN ADB ABW TUS LTG VEC DHA AZG CMB PVV BDA SWT WLX NCR AMF"
                .split(' ')
                .toSet()

        private val marks = Regex("\\p{Mn}+")

        fun fold(s: String) =
            marks.replace(Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD), "")

        private val PORTUGUESE = Locale.forLanguageTag("pt-PT")

        fun country(code: String, language: Locale = Strings.locale): String =
            Locale.Builder().setRegion(code).build().getDisplayCountry(language).ifBlank { code }
    }
}
