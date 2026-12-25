package pt.rasto.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import pt.rasto.app.R
import pt.rasto.app.Strings
import pt.rasto.app.domain.FlightNumber
import pt.rasto.app.domain.LatLon

data class Airport(
    val icao: String,
    val iata: String,
    val name: String,
    val city: String,
    val country: String,
    val lat: Double,
    val lon: Double,
    val size: Int,
    val tz: String,
    val cityPt: String = city,
) {
    val pos
        get() = LatLon(lat, lon)

    val zone: ZoneId
        get() = runCatching { ZoneId.of(tz) }.getOrDefault(ZoneId.of("UTC"))

    val cityName
        get() = (if (Strings.locale.language == "pt") cityPt else city).ifBlank { name }
}

/** A searchable destination: one airport, or all those of a city. */
data class Place(val label: String, val detail: String, val airports: List<Airport>) {
    val code
        get() = if (airports.size == 1) airports[0].iata else airports.joinToString("/") { it.iata }
}

data class Airline(val icao: String, val iata: String, val name: String)

data class LiveAircraft(
    val hex: String,
    val callsign: String,
    val reg: String?,
    val type: String?,
    val pos: LatLon,
    val altFt: Int?,
    val onGround: Boolean,
    val speedKt: Double?,
    val track: Double?,
    val climbFpm: Int?,
    val squawk: String?,
    val selectedAltFt: Int? = null,
    val mach: Double? = null,
    val seenAt: Instant = Instant.now(),
) {
    val emergency
        get() =
            when (squawk) {
                "7700" -> Strings[R.string.squawk_general]
                "7600" -> Strings[R.string.squawk_radio]
                "7500" -> Strings[R.string.squawk_hijack]
                else -> null
            }
}

data class Trail(val points: List<LatLon>, val altitudesFt: List<Int>)

data class CallsignRoute(
    val from: Airport?,
    val to: Airport?,
    val airline: Airline?,
    val iataNumber: String?,
)

data class AircraftInfo(
    val model: String,
    val icaoType: String?,
    val reg: String,
    val hex: String?,
    val owner: String?,
    val photo: String?,
    /** ICAO code of the airline that flies it. */
    val operator: String? = null,
)

data class Movement(
    val airport: Airport?,
    val scheduled: Instant?,
    val revised: Instant?,
    val runway: Instant?,
    val terminal: String?,
    val gate: String?,
    val checkIn: String?,
    val belt: String?,
) {
    val best
        get() = runway ?: revised ?: scheduled

    val delayMin
        get() =
            if (scheduled != null && best != null)
                java.time.Duration.between(scheduled, best).toMinutes().toInt()
            else null
}

data class FlightInfo(
    val number: String,
    val callsign: String?,
    val status: String,
    val airline: Airline?,
    val model: String?,
    val reg: String?,
    val hex: String?,
    val dep: Movement,
    val arr: Movement,
)

data class Punctuality(val medianMin: Int, val flights: Int, val onTimePct: Int?, val latePct: Int?)

@Serializable
data class SavedFlight(
    val id: String,
    val number: String,
    val airlineIata: String = "",
    val airlineName: String = "",
    val from: String,
    val to: String,
    val date: String,
    val depUtc: Long? = null,
    val arrUtc: Long? = null,
    val depNow: Long? = null,
    val arrNow: Long? = null,
    val takeoff: Long? = null,
    val landing: Long? = null,
    val depTerminal: String? = null,
    val depGate: String? = null,
    val arrTerminal: String? = null,
    val arrGate: String? = null,
    val belt: String? = null,
    val status: String = "",
    val aircraftType: String? = null,
    val reg: String? = null,
    val hex: String? = null,
    val callsign: String? = null,
    val booking: String = "",
    val seat: String = "",
    val notes: String = "",
    @SerialName("friend") internal val legacyOwner: String? = null,
    val price: String? = null,
    val checkedAt: Long? = null,
) {
    val localDate: LocalDate
        get() = LocalDate.parse(date)

    val departs: Instant?
        get() = (depNow ?: depUtc)?.let(Instant::ofEpochSecond)

    val arrives: Instant?
        get() = (arrNow ?: arrUtc)?.let(Instant::ofEpochSecond)

    val delayMin: Int?
        get() = if (depUtc != null && depNow != null) ((depNow - depUtc) / 60).toInt() else null

    /** Whether it is over: by its arrival time or, without one, the day after the flight. */
    fun isPast(now: Instant): Boolean =
        arrives?.let { it.plusSeconds(3 * 3600) < now }
            ?: (localDate.plusDays(1).atTime(12, 0).toInstant(java.time.ZoneOffset.UTC) < now)

    fun merge(f: FlightInfo): SavedFlight =
        copy(
            airlineIata = f.airline?.iata ?: airlineIata,
            airlineName = f.airline?.name ?: airlineName,
            depUtc = f.dep.scheduled?.epochSecond ?: depUtc,
            arrUtc = f.arr.scheduled?.epochSecond ?: arrUtc,
            depNow = f.dep.revised?.epochSecond ?: depNow,
            arrNow = f.arr.revised?.epochSecond ?: arrNow,
            takeoff = f.dep.runway?.epochSecond ?: takeoff,
            landing = f.arr.runway?.epochSecond ?: landing,
            depTerminal = f.dep.terminal ?: depTerminal,
            depGate = f.dep.gate ?: depGate,
            arrTerminal = f.arr.terminal ?: arrTerminal,
            arrGate = f.arr.gate ?: arrGate,
            belt = f.arr.belt ?: belt,
            status = f.status,
            aircraftType = pt.rasto.app.domain.Cabin.typeFromModel(f.model) ?: aircraftType,
            reg = f.reg ?: reg,
            hex = f.hex ?: hex,
            callsign = f.callsign ?: callsign,
            checkedAt = Instant.now().epochSecond,
        )
}

/** The saved flight with this number on this day and, if given, from this airport. */
fun List<SavedFlight>.same(number: String, date: LocalDate, from: String? = null): SavedFlight? {
    fun plain(s: String) = FlightNumber.parse(s)?.compact ?: s
    return firstOrNull {
        plain(it.number) == plain(number) &&
            it.localDate == date &&
            (from == null || it.from == from)
    }
}

data class KnownRoute(
    val from: Airport,
    val to: Airport,
    val airline: Airline,
    val numbers: List<Int>,
)

data class Connection(
    val via: Airport,
    val first: List<Airline>,
    val second: List<Airline>,
    val km: Double,
) {
    val same
        get() = first.filter { a -> second.any { it.icao == a.icao } }
}

data class Segment(
    val from: Airport?,
    val to: Airport?,
    val fromIata: String,
    val toIata: String,
    val departs: LocalDateTime,
    val arrives: LocalDateTime,
    val carrier: Airline,
    val operatedBy: String,
    val number: String,
    val aircraft: String?,
)

data class Slice(val minutes: Int, val segments: List<Segment>) {
    val stops
        get() = segments.size - 1
}

data class Fare(
    val id: String,
    val amount: Double,
    val currency: String,
    val seller: String,
    val slices: List<Slice>,
    val live: Boolean,
)

enum class Severity {
    OK,
    MINOR,
    MAJOR,
    UNKNOWN,
}

data class AirportStatus(
    val airport: Airport,
    val severity: Severity,
    val title: String,
    val lines: List<Pair<String, String>>,
    val metar: Metar?,
    val official: Boolean,
)

data class Metar(
    val icao: String,
    val tempC: Double?,
    val windDir: String?,
    val windKt: Int?,
    val gustKt: Int?,
    val visibility: String?,
    val qnh: Double?,
    val wx: String?,
    val category: String?,
    val ceilingFt: Int?,
    val raw: String,
    val at: Instant?,
)

data class Sigmet(
    val name: String,
    val qualifier: String,
    val baseFt: Int?,
    val topFt: Int?,
    val from: Instant?,
    val to: Instant?,
    val ring: List<LatLon>,
)

@Serializable
data class RadarFilter(
    val minAltFt: Int = 0,
    val maxAltFt: Int = 45000,
    val airline: String = "",
    val type: String = "",
    val ground: Boolean = false,
) {
    val active
        get() = this != RadarFilter()

    fun accepts(a: LiveAircraft): Boolean =
        (ground || !a.onGround) &&
            (a.onGround ||
                (a.altFt ?: 0) in minAltFt..maxAltFt ||
                (maxAltFt >= 45000 && (a.altFt ?: 0) >= 45000)) &&
            (airline.isBlank() || a.callsign.startsWith(airline, true)) &&
            (type.isBlank() || a.type?.startsWith(type, true) == true)
}
