package pt.rasto.app.data

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.w3c.dom.Element
import org.w3c.dom.NodeList
import pt.rasto.app.R
import pt.rasto.app.Strings
import pt.rasto.app.domain.*

data class TurbulencePoint(val fraction: Double, val bump: Bump)

data class TurbulenceForecast(
    val points: List<TurbulencePoint>,
    val sigmets: List<Sigmet>,
)

class Weather(private val dir: Directory) {
    suspend fun metars(icaos: List<String>): Map<String, Metar> =
        icaos
            .chunked(80)
            .flatMap {
                Http.json(
                        "https://aviationweather.gov/api/data/metar?ids=${it.joinToString(",")}&format=json"
                    )
                    .list
            }
            .map(::metar)
            .associateBy { it.icao }

    suspend fun taf(icao: String): String? =
        Http.text("https://aviationweather.gov/api/data/taf?ids=$icao&format=raw").trim().ifEmpty {
            null
        }

    suspend fun turbulenceSigmets(): List<Sigmet> =
        Http.json("https://aviationweather.gov/api/data/isigmet?format=json&hazard=turb")
            .list
            .mapNotNull(::sigmet)

    suspend fun radarTiles(): String? {
        val j = Http.json("https://api.rainviewer.com/public/weather-maps.json")
        val path = j["radar"]["past"].list.lastOrNull()["path"].str ?: return null
        return "${j["host"].str}$path/256/{z}/{x}/{y}/2/1_1.png"
    }

    /** Forecast along the route. Null when the flight is beyond the 15 days the model covers. */
    suspend fun turbulence(
        from: LatLon,
        to: LatLon,
        departs: Instant,
        minutes: Int,
    ): TurbulenceForecast? {
        val day = departs.atOffset(ZoneOffset.UTC).toLocalDate()
        val end = departs.plusSeconds(minutes * 60L).atOffset(ZoneOffset.UTC).toLocalDate()
        val ahead = ChronoUnit.DAYS.between(LocalDate.now(ZoneOffset.UTC), end)
        if (ahead > 15 || day.isBefore(LocalDate.now(ZoneOffset.UTC).minusDays(1))) return null
        val km = Geo.distanceKm(from, to)
        val (low, high) = if (km < 700) 500 to 300 else 300 to 200
        val n = (km / 180).roundToInt().coerceIn(6, 24)
        val pts = (0..n).map { Geo.along(from, to, it.toDouble() / n) }
        val vars =
            listOf(low, high).flatMap { l ->
                listOf("wind_speed", "wind_direction", "geopotential_height", "temperature").map {
                    "${it}_${l}hPa"
                }
            } + listOf("wind_gusts_10m", "cape")
        fun List<LatLon>.join(f: (LatLon) -> Double) =
            joinToString(",") { String.format(Locale.ROOT, "%.2f", f(it)) }
        val res =
            Http.json(
                    "https://api.open-meteo.com/v1/forecast?latitude=${pts.join { it.lat }}&longitude=${pts.join { it.lon }}&hourly=${vars.joinToString(",")}&wind_speed_unit=ms&timezone=GMT&start_date=$day&end_date=$end"
                )
                .list
        val start = day.atStartOfDay().toInstant(ZoneOffset.UTC)
        val out = res.mapIndexedNotNull { i, loc ->
            val f = i.toDouble() / n
            val hour =
                ChronoUnit.MINUTES.between(start, departs.plusSeconds((minutes * 60 * f).toLong()))
                    .let { (it / 60.0).roundToInt() }
            bump(loc["hourly"], hour, low, high, i == 0 || i == n)?.let { TurbulencePoint(f, it) }
        }
        if (out.isEmpty()) return null
        val soon = departs < Instant.now().plusSeconds(4 * 3600)
        val sig =
            if (soon)
                runCatching { turbulenceSigmets() }
                    .getOrDefault(emptyList())
                    .filter { s -> pts.any { Geo.inside(it, s.ring) } }
            else emptyList()
        return TurbulenceForecast(out, sig)
    }

    private fun bump(h: JsonElement?, hour: Int, low: Int, high: Int, ends: Boolean): Bump? {
        fun at(k: String) = h[k].list.getOrNull(hour).num
        if (ends)
            return Turbulence.nearGround(
                (at("wind_gusts_10m") ?: return null) * 1.94384,
                at("cape") ?: 0.0,
            )
        fun layer(l: Int): Layer? =
            Layer(
                at("geopotential_height_${l}hPa") ?: return null,
                at("wind_speed_${l}hPa") ?: return null,
                at("wind_direction_${l}hPa") ?: return null,
                at("temperature_${l}hPa") ?: return null,
                l.toDouble(),
            )
        return Turbulence.cruise(layer(low) ?: return null, layer(high) ?: return null)
    }

    /** Airport status: FAA notices in the US and observed weather at the world's large airports. */
    suspend fun airportStatuses(): List<AirportStatus> {
        val metars = runCatching { metars(HUBS) }
        val faa = runCatching {
            parseFaa(Http.text("https://nasstatus.faa.gov/api/airport-status-information"), dir)
        }
        if (metars.isFailure && faa.isFailure) throw metars.exceptionOrNull()!!
        val m = metars.getOrDefault(emptyMap())
        val official = faa.getOrDefault(emptyList()).map { it.copy(metar = m[it.airport.icao]) }
        val seen = official.map { it.airport.icao }.toSet()
        return (official +
                HUBS.filter { it !in seen }
                    .mapNotNull { dir.airport(it) }
                    .map { fromMetar(it, m[it.icao]) })
            .sortedByDescending { it.severity.rank }
    }

    companion object {
        val HUBS =
            ("LPPT LPPR LPFR LPMA LPPD LEMD LEBL LEPA LEMG LFPG LFPO LFMN LFLL EGLL EGKK EGCC EGSS EIDW EBBR EHAM EDDF EDDM EDDB LSZH LSGG LOWW LIRF LIMC EKCH ENGM ESSA EFHK EPWA LKPR LHBP LGAV LTFM LLBG HECA GMMN DNMM HAAB HKJK FAOR FACT FNLU GVAC OMDB OTHH OERK OEJN VIDP VABB VTBS WSSS WMKK WIII RPLL VHHH ZSPD ZBAA RCTP RKSI RJTT RJAA YSSY YMML NZAA PHNL PANC CYYZ CYVR CYUL KJFK KEWR KLGA KBOS KIAD KATL KMIA KMCO KORD KDTW KMSP KDFW KIAH KDEN KPHX KLAS KLAX KSFO KSEA MMMX MPTO SKBO SPJC SCEL SAEZ SBGR SBGL SBBR SBRF SBFZ")
                .split(' ')

        fun metar(j: JsonElement): Metar {
            val ceiling =
                j["clouds"]
                    .list
                    .filter { it["cover"].str in setOf("BKN", "OVC", "OVX") }
                    .mapNotNull { it["base"].num?.toInt() }
                    .minOrNull()
            return Metar(
                j["icaoId"].str.orEmpty(),
                j["temp"].num,
                j["wdir"].str,
                j["wspd"].num?.toInt(),
                j["wgst"].num?.toInt(),
                j["visib"].str,
                j["altim"].num,
                j["wxString"].str,
                j["fltCat"].str,
                ceiling,
                j["rawOb"].str.orEmpty(),
                j["obsTime"].num?.let { Instant.ofEpochSecond(it.toLong()) },
            )
        }

        fun sigmet(j: JsonElement): Sigmet? {
            // Areas with several polygons arrive as lists inside the list; the first one is used.
            val c =
                j["coords"].list.let {
                    if (it.firstOrNull() is JsonObject) it else it.firstOrNull().list
                }
            val ring = c.mapNotNull {
                LatLon(
                    it["lat"].num ?: return@mapNotNull null,
                    it["lon"].num ?: return@mapNotNull null,
                )
            }
            if (ring.size < 3) return null
            return Sigmet(
                j["firName"].str ?: "SIGMET",
                j["qualifier"].str.orEmpty(),
                j["base"].num?.toInt(),
                j["top"].num?.toInt(),
                j["validTimeFrom"].num?.let { Instant.ofEpochSecond(it.toLong()) },
                j["validTimeTo"].num?.let { Instant.ofEpochSecond(it.toLong()) },
                ring,
            )
        }

        fun describe(m: Metar): String {
            val wx = m.wx.orEmpty()
            val sky =
                when {
                    "TS" in wx -> Strings[R.string.wx_thunderstorm]
                    "FZ" in wx -> Strings[R.string.wx_freezing]
                    "SN" in wx -> Strings[R.string.wx_snow]
                    "FG" in wx -> Strings[R.string.wx_fog]
                    "RA" in wx -> Strings[R.string.wx_rain]
                    "DZ" in wx -> Strings[R.string.wx_drizzle]
                    "BR" in wx -> Strings[R.string.wx_mist]
                    "HZ" in wx -> Strings[R.string.wx_haze]
                    m.ceilingFt != null && m.ceilingFt < 1000 -> Strings[R.string.sky_very_low]
                    m.ceilingFt != null -> Strings[R.string.sky_overcast]
                    else -> Strings[R.string.sky_clear]
                }
            val wind =
                when {
                    (m.gustKt ?: 0) >= 30 -> Strings[R.string.wind_gusty]
                    (m.windKt ?: 0) >= 20 -> Strings[R.string.wind_strong]
                    (m.windKt ?: 0) >= 10 -> Strings[R.string.wind_moderate]
                    else -> Strings[R.string.wind_light]
                }
            return "$sky, $wind"
        }

        fun fromMetar(a: Airport, m: Metar?): AirportStatus {
            if (m == null)
                return AirportStatus(
                    a,
                    Severity.UNKNOWN,
                    Strings[R.string.no_observation],
                    emptyList(),
                    null,
                    false,
                )
            val gust = maxOf(m.gustKt ?: 0, m.windKt ?: 0)
            val sev =
                when {
                    m.category == "LIFR" ||
                        gust >= 40 ||
                        "TS" in m.wx.orEmpty() ||
                        "FZ" in m.wx.orEmpty() -> Severity.MAJOR
                    m.category == "IFR" || gust >= 28 || "SN" in m.wx.orEmpty() -> Severity.MINOR
                    else -> Severity.OK
                }
            return AirportStatus(
                a,
                sev,
                when (sev) {
                    Severity.MAJOR -> Strings[R.string.weather_bad]
                    Severity.MINOR -> Strings[R.string.weather_fair]
                    else -> Strings[R.string.weather_good]
                },
                listOf(
                    Strings[R.string.wind] to
                        "${m.windKt ?: 0} kt" +
                            (m.gustKt?.let { ", " + Strings[R.string.gusts, it] } ?: ""),
                    Strings[R.string.visibility] to visibility(m),
                ) +
                    listOfNotNull(
                        m.ceilingFt
                            ?.takeIf { it < 1500 }
                            ?.let { Strings[R.string.cloud_ceiling] to "$it ft" }
                    ),
                m,
                false,
            )
        }

        fun visibility(m: Metar) =
            m.visibility?.let { v ->
                if (v.endsWith("+")) Strings[R.string.visibility_10_km]
                else
                    v.toDoubleOrNull()?.let {
                        String.format(Strings.locale, "%.1f km", it * 1.609)
                    } ?: v
            } ?: Strings[R.string.no_data_inline]

        private fun NodeList.elements() = (0 until length).mapNotNull { item(it) as? Element }

        private fun Element.t(tag: String) =
            getElementsByTagName(tag).item(0)?.textContent?.trim()?.ifEmpty { null }

        fun duration(s: String?): String? =
            s?.replace(" hours", " h")
                ?.replace(" hour", " h")
                ?.replace(" minutes", " min")
                ?.replace(" minute", " min")
                ?.replace(" and ", " ")

        private val reasons =
            mapOf(
                "thunderstorms" to R.string.faa_thunderstorms,
                "wind" to R.string.faa_wind,
                "low ceilings" to R.string.faa_low_ceilings,
                "low visibility" to R.string.faa_low_visibility,
                "volume" to R.string.faa_volume,
                "snow" to R.string.wx_snow,
                "snow/ice" to R.string.faa_snow_ice,
                "fog" to R.string.wx_fog,
                "rain" to R.string.wx_rain,
                "runway construction" to R.string.faa_runway_works,
                "equipment outage" to R.string.faa_equipment,
                "staffing" to R.string.faa_staffing,
                "disabled aircraft" to R.string.faa_disabled_aircraft,
                ":wx" to R.string.faa_weather,
                "tm initiatives" to R.string.faa_traffic_management,
                "ad ap clsd" to R.string.faa_airport_closed,
            )

        private fun reason(s: String?) =
            s?.let { r ->
                (reasons[r.lowercase()]
                        ?: reasons.entries.firstOrNull { it.key in r.lowercase() }?.value)
                    ?.let { Strings[it] } ?: r
            } ?: Strings[R.string.reason_unknown]

        private val FULL_CLOSURE = Regex("AD AP CLSD \\d{10}")

        private val FAA_DAY = Regex("([A-Z][a-z]{2}) (\\d{1,2}) at (\\d{1,2}):(\\d{2}) UTC\\.?")
        private val FAA_HOUR = Regex("(1[0-2]|[1-9]):(\\d{2}) ([ap])m ([A-Z]+)\\.?")
        private val MONTHS =
            listOf(
                "Jan",
                "Feb",
                "Mar",
                "Apr",
                "May",
                "Jun",
                "Jul",
                "Aug",
                "Sep",
                "Oct",
                "Nov",
                "Dec",
            )

        /** Hours from UTC of the zones the FAA writes. */
        private val FAA_ZONES =
            mapOf(
                "EST" to -5,
                "EDT" to -4,
                "CST" to -6,
                "CDT" to -5,
                "MST" to -7,
                "MDT" to -6,
                "PST" to -8,
                "PDT" to -7,
                "AKST" to -9,
                "AKDT" to -8,
                "HST" to -10,
                "UTC" to 0,
                "GMT" to 0,
            )

        /**
         * When something ends, from "Dec 25 at 17:00 UTC." or "6:45 pm EST". The FAA leaves out the
         * year and the day: a reopening is the next one with that date, and an hour the nearest.
         */
        internal fun faaInstant(text: String, now: Instant): Instant? {
            val today = now.atOffset(ZoneOffset.UTC)
            FAA_DAY.matchEntire(text)?.destructured?.let { (month, day, hour, minute) ->
                return (0..1).firstNotNullOfOrNull { ahead ->
                    runCatching {
                        LocalDateTime.of(
                                today.year + ahead,
                                MONTHS.indexOf(month) + 1,
                                day.toInt(),
                                hour.toInt(),
                                minute.toInt(),
                            )
                            .toInstant(ZoneOffset.UTC)
                    }
                        .getOrNull()
                        ?.takeIf { it > now.minus(1, ChronoUnit.DAYS) }
                }
            }
            FAA_HOUR.matchEntire(text)?.destructured?.let { (hour, minute, half, zone) ->
                val offset = ZoneOffset.ofHours(FAA_ZONES[zone] ?: return null)
                val time =
                    runCatching {
                        LocalTime.of(
                            hour.toInt() % 12 + (if (half == "p") 12 else 0),
                            minute.toInt(),
                        )
                    }
                        .getOrNull() ?: return null
                val day = now.atOffset(offset).toLocalDate()
                return (-1L..1L)
                    .map { day.plusDays(it).atTime(time).toInstant(offset) }
                    .minBy { Duration.between(now, it).abs() }
            }
            return null
        }

        /** That moment on the clocks of the airport, with the date if it is not today there. */
        private fun faaTime(text: String?, zone: ZoneId, now: Instant): String? {
            val at = faaInstant(text ?: return null, now)?.atZone(zone) ?: return text
            val clock = at.format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT))
            if (at.toLocalDate() == now.atZone(zone).toLocalDate())
                return Strings[R.string.local_time, clock]
            val day = at.format(DateTimeFormatter.ofPattern("d MMM", Strings.locale))
            return Strings[R.string.airport_local_time, day.replace(".", ""), clock]
        }

        fun parseFaa(
            xml: String,
            dir: Directory,
            now: Instant = Instant.now(),
        ): List<AirportStatus> {
            val doc =
                DocumentBuilderFactory.newInstance()
                    .newDocumentBuilder()
                    .parse(xml.byteInputStream())
                    .documentElement
            val out = LinkedHashMap<String, AirportStatus>()
            fun Element.time(tag: String) =
                dir.airport(t("ARPT"))?.let { faaTime(t(tag), it.zone, now) }
            fun add(e: Element, sev: Severity, title: String, vararg lines: Pair<String, String?>) {
                val a = dir.airport(e.t("ARPT")) ?: return
                val fresh =
                    listOf(Strings[R.string.reason] to reason(e.t("Reason"))) +
                        lines.mapNotNull { (k, v) -> v?.let { k to it } }
                val old = out[a.icao]
                out[a.icao] =
                    if (old == null) AirportStatus(a, sev, title, fresh, null, true)
                    else
                        old.copy(
                            severity = if (sev.rank > old.severity.rank) sev else old.severity,
                            title = if (sev.rank > old.severity.rank) title else old.title,
                            lines = (old.lines + fresh).distinctBy { it.first },
                        )
            }
            doc.getElementsByTagName("Program").elements().forEach {
                add(
                    it,
                    Severity.MAJOR,
                    Strings[R.string.faa_ground_stop],
                    Strings[R.string.until] to it.time("End_Time"),
                )
            }
            doc.getElementsByTagName("Ground_Delay").elements().forEach {
                add(
                    it,
                    Severity.MAJOR,
                    Strings[R.string.faa_ground_delay],
                    Strings[R.string.average_delay] to duration(it.t("Avg")),
                    Strings[R.string.longest_delay] to duration(it.t("Max")),
                )
            }
            doc.getElementsByTagName("Delay").elements().forEach { e ->
                val dep =
                    (e.getElementsByTagName("Arrival_Departure").item(0) as? Element)?.getAttribute(
                        "Type"
                    ) != "Arrival"
                add(
                    e,
                    Severity.MINOR,
                    if (dep) Strings[R.string.faa_departure_delay]
                    else Strings[R.string.faa_arrival_delay],
                    (if (dep) Strings[R.string.departures] else Strings[R.string.arrivals]) to
                        listOfNotNull(duration(e.t("Min")), duration(e.t("Max")))
                            .joinToString(" – ")
                            .ifEmpty { null },
                )
            }
            // The FAA also lists partial restrictions here ("CLSD TO NON SKED TRANSIENT GA"), which
            // do not affect passengers.
            doc.getElementsByTagName("Airport")
                .elements()
                .filter { FULL_CLOSURE.containsMatchIn(it.t("Reason").orEmpty()) }
                .forEach {
                    add(
                        it,
                        Severity.MAJOR,
                        Strings[R.string.faa_closure],
                        Strings[R.string.reopens] to it.time("Reopen"),
                    )
                }
            return out.values.toList()
        }
    }
}

val Severity.rank
    get() =
        when (this) {
            Severity.MAJOR -> 3
            Severity.MINOR -> 2
            Severity.OK -> 1
            Severity.UNKNOWN -> 0
        }
