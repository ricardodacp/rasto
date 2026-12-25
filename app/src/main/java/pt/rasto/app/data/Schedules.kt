package pt.rasto.app.data

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import pt.rasto.app.R
import pt.rasto.app.Strings

class MissingKey(val service: String) : IllegalStateException("Missing key for $service")

/** Times, gates and punctuality from AeroDataBox (through RapidAPI), with the user's own key. */
class Schedules(
    private val dir: Directory,
    private val key: () -> String?,
    private val spend: (Int) -> Unit,
) {
    private val turn = Mutex()
    private var last = 0L

    private suspend fun get(path: String, units: Int): JsonElement {
        val k = key()?.ifBlank { null } ?: throw MissingKey("AeroDataBox")
        // The free plan accepts one request per second.
        turn.withLock {
            (last + 1100 - System.currentTimeMillis()).let { if (it > 0) delay(it) }
            last = System.currentTimeMillis()
        }
        val r =
            Http.json(
                "https://aerodatabox.p.rapidapi.com/$path",
                mapOf("X-RapidAPI-Key" to k, "X-RapidAPI-Host" to "aerodatabox.p.rapidapi.com"),
            )
        spend(units)
        return r
    }

    suspend fun flight(number: String, date: LocalDate): List<FlightInfo> =
        get(
                "flights/Number/${number.filter(Char::isLetterOrDigit)}/$date?dateLocalRole=Departure",
                2,
            )
            .list
            .map { flight(it, dir) }

    suspend fun ofAircraft(reg: String, date: LocalDate): List<FlightInfo> =
        get("flights/Reg/$reg/$date", 2).list.map { flight(it, dir) }.sortedBy { it.dep.scheduled }

    /** The board of an airport. Each request covers 12 hours at most. */
    suspend fun board(
        airport: Airport,
        from: LocalDateTime,
        departures: Boolean,
    ): List<FlightInfo> {
        val to = from.plusMinutes(11 * 60 + 59)
        val f = { t: LocalDateTime -> t.withSecond(0).withNano(0).toString().take(16) }
        val j =
            get(
                "flights/airports/Icao/${airport.icao}/${f(from)}/${f(to)}?direction=${if (departures) "Departure" else "Arrival"}&withLeg=true&withCancelled=true&withCodeshared=true&withCargo=false&withPrivate=false",
                2,
            )
        return j[if (departures) "departures" else "arrivals"].list.map {
            flight(it, dir, if (departures) airport else null, if (departures) null else airport)
        }
    }

    suspend fun between(from: List<Airport>, to: List<Airport>, date: LocalDate): List<FlightInfo> {
        val dest = to.map { it.icao }.toSet()
        return from
            .flatMap { a ->
                board(a, date.atStartOfDay(), true) + board(a, date.atTime(12, 0), true)
            }
            .filter { it.arr.airport?.icao in dest }
            .distinctBy { it.number to it.dep.scheduled }
            .sortedBy { it.dep.scheduled }
    }

    suspend fun punctuality(number: String, arrivalIcao: String?): Punctuality? {
        val all =
            get("flights/${number.filter(Char::isLetterOrDigit)}/delays", 6)["destinations"].list
        return punctuality(all.filter { it["airportIcao"].str == arrivalIcao }.ifEmpty { all })
    }

    companion object {
        private fun time(j: JsonElement?): Instant? =
            j["utc"].str?.let {
                runCatching { OffsetDateTime.parse(it.replace(' ', 'T')).toInstant() }.getOrNull()
            }

        private fun movement(j: JsonElement?, dir: Directory, fallback: Airport?) =
            Movement(
                dir.airport(j["airport"]["icao"].str)
                    ?: dir.airport(j["airport"]["iata"].str)
                    ?: fallback,
                time(j["scheduledTime"]),
                time(j["revisedTime"]) ?: time(j["predictedTime"]),
                time(j["runwayTime"]),
                j["terminal"].str,
                j["gate"].str,
                j["checkInDesk"].str,
                j["baggageBelt"].str,
            )

        fun flight(j: JsonElement, dir: Directory, from: Airport? = null, to: Airport? = null) =
            FlightInfo(
                j["number"].str.orEmpty(),
                j["callSign"].str,
                j["status"].str ?: "Unknown",
                j["airline"]["name"].str?.let {
                    Airline(
                        j["airline"]["icao"].str.orEmpty(),
                        j["airline"]["iata"].str.orEmpty(),
                        it,
                    )
                },
                j["aircraft"]["model"].str,
                j["aircraft"]["reg"].str,
                j["aircraft"]["modeS"].str,
                movement(j["departure"], dir, from),
                movement(j["arrival"], dir, to),
            )

        fun minutes(s: String?): Int? {
            val neg = s?.startsWith("-") == true
            val p = s?.trimStart('-')?.split(':') ?: return null
            val days = p[0].substringBefore('.', "0").toIntOrNull() ?: 0
            val h = p[0].substringAfter('.').toIntOrNull() ?: return null
            val m = p.getOrNull(1)?.toIntOrNull() ?: return null
            return (days * 1440 + h * 60 + m) * if (neg) -1 else 1
        }

        /** Merges the hourly statistics, weighted by their number of flights. */
        fun punctuality(rows: List<JsonElement>): Punctuality? {
            val use = rows.filter {
                (it["numConsideredFlights"].num ?: 0.0) > 0 &&
                    minutes(it["medianDelay"].str) != null
            }
            val n =
                use.sumOf { it["numConsideredFlights"].num!! }.toInt().takeIf { it > 0 }
                    ?: return null
            val median =
                use.sumOf { minutes(it["medianDelay"].str)!! * it["numConsideredFlights"].num!! } /
                    n
            var late = 0.0
            var counted = 0.0
            use.forEach { r ->
                r["numFlightsDelayedBrackets"].list.forEach { b ->
                    val c = b["num"].num ?: 0.0
                    counted += c
                    if ((minutes(b["delayedFrom"].str) ?: Int.MIN_VALUE) >= 15) late += c
                }
            }
            val latePct = if (counted > 0) (late / counted * 100).roundToInt() else null
            return Punctuality(median.roundToInt(), n, latePct?.let { 100 - it }, latePct)
        }

        fun label(status: String) =
            when (status) {
                "Expected" -> Strings[R.string.status_expected]
                "EnRoute" -> Strings[R.string.status_en_route]
                "CheckIn" -> Strings[R.string.status_check_in]
                "Boarding" -> Strings[R.string.status_boarding]
                "GateClosed" -> Strings[R.string.status_gate_closed]
                "Departed" -> Strings[R.string.status_departed]
                "Delayed" -> Strings[R.string.status_delayed]
                "Approaching" -> Strings[R.string.status_approaching]
                "Arrived" -> Strings[R.string.status_arrived]
                "Canceled" -> Strings[R.string.status_cancelled]
                "Diverted" -> Strings[R.string.status_diverted]
                "CanceledUncertain" -> Strings[R.string.status_maybe_cancelled]
                else -> Strings[R.string.status_scheduled]
            }
    }
}

/** Prices and seats on sale from Duffel. Test keys return made-up flights. */
class Fares(private val dir: Directory, private val key: () -> String?) {
    suspend fun search(
        from: String,
        to: String,
        out: LocalDate,
        back: LocalDate?,
        adults: Int,
        cabin: String,
        directOnly: Boolean,
    ): List<Fare> {
        val k = key()?.ifBlank { null } ?: throw MissingKey("Duffel")
        val slice = { a: String, b: String, d: LocalDate ->
            """{"origin":"$a","destination":"$b","departure_date":"$d"}"""
        }
        val body =
            """{"data":{"slices":[${listOfNotNull(slice(from, to, out), back?.let { slice(to, from, it) }).joinToString(",")}],"passengers":[${List(adults) { """{"type":"adult"}""" }.joinToString(",")}],"cabin_class":"$cabin","max_connections":${if (directOnly) 0 else 1}}}"""
        return parse(
            Http.json(
                "https://api.duffel.com/air/offer_requests?return_offers=true&supplier_timeout=20000",
                mapOf(
                    "Authorization" to "Bearer $k",
                    "Duffel-Version" to "v2",
                    "Accept" to "application/json",
                ),
                body,
            ),
            dir,
        )
    }

    companion object {
        fun parse(j: JsonElement, dir: Directory): List<Fare> =
            j["data"]["offers"]
                .list
                .mapNotNull { o ->
                    Fare(
                        o["id"].str ?: return@mapNotNull null,
                        o["total_amount"].num ?: return@mapNotNull null,
                        o["total_currency"].str.orEmpty(),
                        o["owner"]["name"].str.orEmpty(),
                        o["slices"].list.map { s ->
                            val segs =
                                s["segments"].list.map { g ->
                                    val c = g["marketing_carrier"]
                                    Segment(
                                        dir.airport(g["origin"]["iata_code"].str),
                                        dir.airport(g["destination"]["iata_code"].str),
                                        g["origin"]["iata_code"].str.orEmpty(),
                                        g["destination"]["iata_code"].str.orEmpty(),
                                        LocalDateTime.parse(g["departing_at"].str!!),
                                        LocalDateTime.parse(g["arriving_at"].str!!),
                                        Airline(
                                            c["icao_code"].str.orEmpty(),
                                            c["iata_code"].str.orEmpty(),
                                            c["name"].str.orEmpty(),
                                        ),
                                        g["operating_carrier"]["name"].str.orEmpty(),
                                        g["marketing_carrier_flight_number"].str.orEmpty(),
                                        g["aircraft"]["name"].str,
                                    )
                                }
                            Slice(
                                s["duration"].str?.let {
                                    runCatching { Duration.parse(it).toMinutes().toInt() }
                                        .getOrNull()
                                } ?: 0,
                                segs,
                            )
                        },
                        o["live_mode"].str == "true",
                    )
                }
                .sortedBy { it.amount }
    }
}
