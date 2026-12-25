package pt.rasto.app.data

import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import pt.rasto.app.domain.Bounds
import pt.rasto.app.domain.Geo
import pt.rasto.app.domain.LatLon

data class LiveResult(val aircraft: List<LiveAircraft>, val source: String, val wide: Boolean)

/** Live positions: adsb.lol and adsb.fi up close, OpenSky for large areas. */
class Live(private val dir: Directory) {
    private val worldLock = Mutex()
    private var world: LiveResult? = null
    private var worldAt = Instant.EPOCH
    private val routes = HashMap<String, CallsignRoute?>()

    /** The type of each aircraft seen up close. OpenSky does not send it. */
    private val types = ConcurrentHashMap<String, String>()

    suspend fun inView(center: LatLon, bounds: Bounds): LiveResult {
        val radiusNm = Geo.distanceKm(center, LatLon(bounds.north, bounds.east)) / Geo.KM_PER_NM
        if (radiusNm <= 250) {
            val where = Triple(fmt(center.lat), fmt(center.lon), radiusNm.toInt().coerceAtLeast(10))
            runCatching {
                Http.json(
                    "https://api.adsb.lol/v2/point/${where.first}/${where.second}/${where.third}"
                )
            }
                .onSuccess {
                    return LiveResult(
                        remember(it["ac"].list.mapNotNull(::readsb)),
                        "adsb.lol",
                        false,
                    )
                }
            currentCoroutineContext().ensureActive()
            runCatching {
                Http.json(
                    "https://opendata.adsb.fi/api/v2/lat/${where.first}/lon/${where.second}/dist/${where.third}"
                )
            }
                .onSuccess {
                    return LiveResult(
                        remember(it["aircraft"].list.mapNotNull(::readsb)),
                        "adsb.fi",
                        false,
                    )
                }
        }
        currentCoroutineContext().ensureActive()
        val all = world()
        return withContext(Dispatchers.Default) { all.copy(aircraft = all.aircraft.map(::typed)) }
    }

    internal fun remember(seen: List<LiveAircraft>) = seen.onEach { a ->
        a.type?.let { types[a.hex.lowercase()] = it }
    }

    internal fun typed(a: LiveAircraft): LiveAircraft =
        if (a.type != null) a else types[a.hex.lowercase()]?.let { a.copy(type = it) } ?: a

    /** Anonymous OpenSky access has a daily limit, so the world view refreshes only every 90 s. */
    suspend fun world(): LiveResult = worldLock.withLock {
        world?.let { if (Duration.between(worldAt, Instant.now()).seconds < 90) return it }
        val list =
            Http.json("https://opensky-network.org/api/states/all")["states"]
                .list
                .mapNotNull(::openSky)
        LiveResult(list, "OpenSky", true).also {
            world = it
            worldAt = Instant.now()
        }
    }

    suspend fun byHex(hex: String) = find("hex", hex)

    suspend fun find(kind: String, value: String): LiveAircraft? =
        findAll(kind, value).firstOrNull()

    suspend fun findAll(kind: String, value: String): List<LiveAircraft> =
        Http.json("https://api.adsb.lol/v2/$kind/${value.trim().replace(" ", "")}")["ac"]
            .list
            .mapNotNull(::readsb)
            .let(::remember)

    suspend fun trail(hex: String): Trail? {
        val path =
            Http.json(
                    "https://opensky-network.org/api/tracks/all?icao24=${hex.lowercase()}&time=0"
                )["path"]
                .list
        val pts = path.mapNotNull { p ->
            if (p.list.size < 4) return@mapNotNull null
            LatLon(
                p.list[1].num ?: return@mapNotNull null,
                p.list[2].num ?: return@mapNotNull null,
            ) to ((p.list[3].num ?: 0.0) / 0.3048).toInt().coerceAtLeast(0)
        }
        return if (pts.size < 2) null
        else Trail(Geo.unwrap(pts.map { it.first }), pts.map { it.second })
    }

    suspend fun route(callsign: String): CallsignRoute? {
        val cs =
            callsign.trim().ifEmpty {
                return null
            }
        if (cs in routes) return routes[cs]
        val r =
            try {
                Http.json("https://api.adsbdb.com/v0/callsign/$cs")["response"]["flightroute"]
            } catch (e: ApiError) {
                if (e.code == 404) null else throw e
            }
        val out = r?.let {
            val al = it["airline"]
            CallsignRoute(
                dir.airport(it["origin"]["icao_code"].str),
                dir.airport(it["destination"]["icao_code"].str),
                al["name"].str?.let { n ->
                    Airline(al["icao"].str.orEmpty(), al["iata"].str.orEmpty(), n)
                },
                it["callsign_iata"].str,
            )
        }
        routes[cs] = out
        return out
    }

    suspend fun aircraft(hexOrReg: String): AircraftInfo? {
        val a =
            try {
                Http.json("https://api.adsbdb.com/v0/aircraft/$hexOrReg")["response"]["aircraft"]
            } catch (e: ApiError) {
                if (e.code == 404) null else throw e
            }
        return a?.let {
            it["icao_type"].str?.let { t ->
                it["mode_s"].str?.let { h -> types[h.lowercase()] = t }
            }
            AircraftInfo(
                listOfNotNull(it["manufacturer"].str, it["type"].str).joinToString(" "),
                it["icao_type"].str,
                it["registration"].str.orEmpty(),
                it["mode_s"].str,
                it["registered_owner"].str,
                it["url_photo_thumbnail"].str,
                it["registered_owner_operator_flag_code"].str,
            )
        }
    }

    companion object {
        private fun fmt(d: Double) = String.format(Locale.ROOT, "%.3f", d)

        fun readsb(a: JsonElement): LiveAircraft? {
            val ground = a["alt_baro"].str == "ground"
            return LiveAircraft(
                hex = a["hex"].str ?: return null,
                callsign = a["flight"].str.orEmpty(),
                reg = a["r"].str,
                type = a["t"].str,
                pos = LatLon(a["lat"].num ?: return null, a["lon"].num ?: return null),
                altFt = if (ground) 0 else (a["alt_baro"].num ?: a["alt_geom"].num)?.toInt(),
                onGround = ground,
                speedKt = a["gs"].num,
                track = a["track"].num ?: a["true_heading"].num,
                climbFpm = (a["baro_rate"].num ?: a["geom_rate"].num)?.toInt(),
                squawk = a["squawk"].str,
                selectedAltFt = a["nav_altitude_mcp"].num?.toInt(),
                mach = a["mach"].num,
                seenAt = Instant.now().minusMillis(((a["seen_pos"].num ?: 0.0) * 1000).toLong()),
            )
        }

        fun openSky(e: JsonElement): LiveAircraft? {
            val s = e.list
            if (s.size < 15) return null
            return LiveAircraft(
                hex = s[0].str ?: return null,
                callsign = s[1].str.orEmpty(),
                reg = null,
                type = null,
                pos = LatLon(s[6].num ?: return null, s[5].num ?: return null),
                altFt = s[7].num?.let { (it / 0.3048).toInt() },
                onGround = s[8].str == "true",
                speedKt = s[9].num?.times(1.94384),
                track = s[10].num,
                climbFpm = s[11].num?.let { (it * 196.85).toInt() },
                squawk = s[14].str,
                seenAt = s[3].num?.let { Instant.ofEpochSecond(it.toLong()) } ?: Instant.now(),
            )
        }
    }
}
