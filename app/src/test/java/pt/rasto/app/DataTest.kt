package pt.rasto.app

import android.content.ContextWrapper
import java.io.File
import java.time.Instant
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import pt.rasto.app.data.*
import pt.rasto.app.domain.*
import pt.rasto.app.ui.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DataTest {
    private val dir = Directory { File("src/main/assets/$it").inputStream() }

    private fun res(name: String) = File("src/test/resources/$name").readText()

    @Test
    fun `first edit after creating a store is persisted without another change`() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val folder = File(app.cacheDir, "first-edit").apply { mkdirs() }
        val context =
            object : ContextWrapper(app) {
                override fun getFilesDir() = folder
            }
        val scope = CoroutineScope(SupervisorJob())
        try {
            val store = Store(context, scope)
            store.edit { it.copy(notify = true) }
            val file = File(folder, "rasto.json")
            withTimeout(5000) { while (!file.exists()) delay(10) }
            assertTrue(json.decodeFromString<Saved>(file.readText()).notify)
        } finally {
            scope.cancel()
        }
    }

    private val liveries = Liveries { File("src/main/assets/$it").inputStream() }

    @Test
    fun `every livery has its pictures and a known model and airline`() {
        val files = File("src/main/assets/liveries")
        val lines = File(files, "index.tsv").readLines().map { it.split('\t') }
        for ((model, livery, _) in lines) {
            for (view in listOf("side", "top")) {
                assertTrue(
                    "$view $model $livery",
                    File(files, "$view/$model-$livery.webp").exists(),
                )
            }
        }
        assertEquals(Airframe.names.keys, lines.map { it[0] }.toSet())
        assertEquals(Airframe.names.keys, lines.filter { it[1] == "neutral" }.map { it[0] }.toSet())
        assertEquals(lines.size, File(files, "side").list()!!.size)
        assertEquals(lines.size, File(files, "top").list()!!.size)
        val codes = lines.flatMap { it[2].split(' ') }.filter(String::isNotEmpty).toSet()
        assertTrue(codes.all { it.matches(Regex("[A-Z]{3}")) })
        // Every type leads to pictures that exist.
        for (type in Cabin.all.map { it.first } + Airframe.names.keys) {
            assertTrue(type, Airframe.models(type).isNotEmpty())
            assertTrue(type, Airframe.names.keys.containsAll(Airframe.models(type)))
        }
    }

    @Test
    fun `an aircraft wears the livery of who flies it on its own model or the closest`() {
        val tap = liveries.of("A320", "TAP")!!
        assertEquals("A320-TAP", tap.name)
        assertTrue(tap.exact)
        // The neo has no drawing of its own.
        val neo = liveries.of("A20N", "TAP")!!
        assertEquals("A320", neo.model)
        assertFalse(neo.exact)
        // A subsidiary, and a regional airline that flies for another one.
        assertEquals("TAP", liveries.of("E190", "PGA")!!.name.substringAfter('-'))
        assertEquals("DAL", liveries.of("E75L", "SKW", null, "DAL")!!.airline)
        // Without a livery the model is still the right one.
        val plain = liveries.of("B77W", "XXX", "")!!
        assertEquals("B77W-neutral", plain.name)
        assertNull(plain.airline)
        assertTrue(plain.exact)
        assertNull(liveries.of("C172", "TAP"))
        assertNull(liveries.of(null, "TAP"))
        assertEquals("TAP", Liveries.operator("TAP1234 "))
        assertNull(Liveries.operator("CSTNG"))
    }

    @Test
    fun `an aircraft seen up close keeps its type over large areas`() {
        val live = Live(dir)
        val near =
            LiveAircraft(
                "4951C7",
                "TAP1",
                null,
                "A320",
                LatLon(0.0, 0.0),
                0,
                false,
                0.0,
                0.0,
                0,
                null,
            )
        val far = near.copy(hex = "4951c7", type = null)
        assertNull(live.typed(far).type)
        live.remember(listOf(near))
        assertEquals("A320", live.typed(far).type)
        assertNull(live.typed(far.copy(hex = "abcdef")).type)
    }

    @Test
    fun `the registry corrects the announced type until the aircraft changes`() {
        val f = SavedFlight("1", "TP 1", from = "LPPT", to = "LPPR", date = "2026-12-30")
        val x = FlightExtras()
        val announced = f.copy(aircraftType = "A320", reg = "CS-TJA")
        x.info = Load.Ok(AircraftInfo("Airbus A321", "A321", "CS-TJA", null, null, null, "TAP"))
        assertEquals("A321", x.typeOf(announced))
        assertEquals("A320", x.typeOf(announced.copy(reg = "CS-TNG")))
        assertNull(x.typeOf(f))
    }

    @Test
    fun `older imported flights stay on disk but are excluded from trips and alerts`() {
        val old =
            """
            {"displayName":"Ana","flights":[
              {"id":"1","number":"BA 430","from":"EGLL","to":"EHAM","date":"2026-12-30"},
              {"id":"2","number":"BA 430","from":"EGLL","to":"EHAM","date":"2026-12-30","friend":"Jo"}
            ]}
        """
        val saved = json.decodeFromString<Saved>(old)
        assertEquals("1", saved.flights.single().id)
        val updated = json.encodeToString(Saved.serializer(), saved.copy(notify = true))
        val restored = json.decodeFromString<Saved>(updated)
        assertEquals("1", restored.flights.single().id)
        assertEquals("Jo", restored.records.single { it.id == "2" }.legacyOwner)
    }

    @Test
    fun `map keeps nearby aircraft across the dateline and skips distant positions`() {
        val crossing = Bounds(-20.0, 170.0, 10.0, -170.0)
        assertTrue(crossing.nearby(LatLon(0.0, -179.0)))
        assertTrue(crossing.nearby(LatLon(0.0, 169.0)))
        assertFalse(crossing.nearby(LatLon(0.0, 10.0)))
        assertFalse(crossing.nearby(LatLon(65.0, 175.0)))
        assertTrue(Bounds(-85.0, -180.0, 85.0, 180.0).nearby(LatLon(25.0, -95.0)))
    }

    @Test
    fun `changing an aircraft does not leave a stale details screen in history`() {
        val m = AppModel(RuntimeEnvironment.getApplication() as RastoApp)
        m.open(Page.Aircraft("a"))
        m.open(Page.Aircraft("b"))
        assertTrue(m.back())
        assertEquals(Page.Trips, m.page)
    }

    @Test
    fun `the directory finds airports without accents`() {
        assertEquals("LPPR", dir.search("porto").first().airports.first().icao)
        assertEquals(
            "GRU",
            dir.search("sao paulo").first { it.airports.size == 1 }.airports[0].iata,
        )
        assertTrue(dir.search("london").first().airports.size > 3)
        assertEquals("Brussels", dir.airport("BRU")!!.cityName)
        assertEquals("London", dir.airport("LGW")!!.cityName)
        assertEquals("BRU", dir.search("zaventem").first().airports[0].iata)
        assertEquals("Lyon", dir.airport("LYS")!!.cityName)
        assertEquals("Toulouse", dir.airport("TLS")!!.cityName)
        assertEquals("LYS", dir.search("colombier").first().airports[0].iata)
        for ((q, code) in
            listOf(
                "amesterdao" to "AMS",
                "amsterdam" to "AMS",
                "chania" to "CHQ",
                "souda" to "CHQ",
                "lanzarote" to "ACE",
                "bergamo" to "BGY",
            )) assertTrue(q, dir.search(q).any { p -> p.airports.any { it.iata == code } })
        listOf("bruxelas", "brussels").forEach { q ->
            assertTrue(q, dir.search(q).first().airports.any { it.iata == "BRU" })
        }
        assertEquals("Europe/Lisbon", dir.airport("OPO")!!.zone.id)
        assertEquals("America/New_York", dir.airport("JFK")!!.zone.id)
        assertTrue(dir.airports.all { runCatching { java.time.ZoneId.of(it.tz) }.isSuccess })
    }

    @Test
    @Config(qualifiers = "pt-rPT")
    fun `cities and words follow the language`() {
        assertEquals("Bruxelas", dir.airport("BRU")!!.cityName)
        assertEquals("Londres", dir.airport("LGW")!!.cityName)
        assertEquals("Lyon", dir.airport("LYS")!!.cityName)
        assertEquals("Todos os aeroportos · Reino Unido", dir.search("london").first().detail)
        assertEquals("Voo calmo do início ao fim", outlook(List(5) { Bump.SMOOTH }))
        assertEquals("12 min depois", medianText(12))
        assertEquals("1 h 05", 65.asDuration())
        val everyLondon = dir.search("london").first()
        RuntimeEnvironment.setQualifiers("en")
        assertEquals("London", dir.renamed(everyLondon).label)
        assertEquals("All airports · United Kingdom", dir.renamed(everyLondon).detail)
        assertEquals("London", dir.airport("LGW")!!.cityName)
        assertEquals("Smooth flight from start to finish", outlook(List(5) { Bump.SMOOTH }))
    }

    @Test
    fun `known routes between cities`() = runBlocking {
        val lhr = listOf(dir.airport("LHR")!!)
        val ams = listOf(dir.airport("AMS")!!)
        assertTrue(dir.direct(lhr, ams).map { it.airline.iata }.containsAll(listOf("BA", "KL")))
        assertTrue(
            "no cargo",
            dir.direct(lhr, ams).none { it.airline.icao in setOf("BCS", "DHK", "FDX", "UPS") },
        )
        val via = dir.connections(listOf(dir.airport("OPO")!!), listOf(dir.airport("JFK")!!))
        assertTrue(via.any { it.via.iata == "LIS" && it.same.any { a -> a.icao == "TAP" } })
        assertTrue(via.none { it.via.iata == "OPO" || it.via.iata == "JFK" })
        assertEquals("TAP", dir.airlineByIata("TP")!!.icao)
    }

    @Test
    fun `faa closures are not partial restrictions`() {
        val s = Weather.parseFaa(res("faa.xml"), dir).associateBy { it.airport.iata }
        assertEquals(setOf("MCO", "JFK", "MSP"), s.keys)
        assertEquals("Departures halted", s["MCO"]!!.title)
        assertTrue("Average delay" to "1 h 33 min" in s["JFK"]!!.lines)
        assertEquals("Reason" to "wind", s["JFK"]!!.lines[0])
        val full =
            "<X><Airport><ARPT>LAX</ARPT><Reason>!LAX 05/277 LAX AD AP CLSD 2612241500-2612251700</Reason><Reopen>Dec 25</Reopen></Airport></X>"
        assertEquals("Closure", Weather.parseFaa(full, dir).single().title)
    }

    @Test
    fun `real metar and sigmet`() {
        val m =
            Json.parseToJsonElement(res("metar.json")).list.map(Weather::metar).associateBy {
                it.icao
            }
        assertEquals("IFR", m["EBBR"]!!.category)
        assertEquals("drizzle, moderate wind", Weather.describe(m["EBBR"]!!))
        assertEquals(700, m["EBBR"]!!.ceilingFt)
        val raw = Json.parseToJsonElement(res("isigmet.json")).list
        val s = raw.mapNotNull(Weather::sigmet)
        assertTrue("${s.size} of ${raw.size}", s.isNotEmpty() && s.all { it.ring.size >= 3 })
    }

    @Test
    fun `live positions`() {
        val a =
            Json.parseToJsonElement(res("readsb.json"))["ac"].list.mapNotNull(Live::readsb).first()
        assertEquals("BAW247", a.callsign)
        assertEquals("A35K", a.type)
        assertEquals(35000, a.altFt)
        assertFalse(a.onGround)
        val o =
            Json.parseToJsonElement(res("opensky.json"))["states"].list.mapNotNull(Live::openSky)
        assertTrue(o.size > 10)
        assertTrue(o.filter { !it.onGround }.all { (it.altFt ?: 0) in -1500..60000 })
    }

    @Test
    fun `aerodatabox follows its specification`() {
        val j =
            Json.parseToJsonElement(
                """{"number":"BA 430","status":"Delayed","callSign":"BAW430","airline":{"name":"British Airways","iata":"BA","icao":"BAW"},"aircraft":{"reg":"G-ABCD","model":"Airbus A320 NEO"},
            "departure":{"airport":{"iata":"LHR","icao":"EGLL"},"scheduledTime":{"utc":"2027-03-10 09:40Z","local":"2027-03-10 09:40+00:00"},"revisedTime":{"utc":"2027-03-10 10:05Z"},"terminal":"Main","gate":"12"},
            "arrival":{"airport":{"icao":"EHAM"},"scheduledTime":{"utc":"2027-03-10 12:00Z"}}}"""
            )
        val f = Schedules.flight(j, dir)
        assertEquals(25, f.dep.delayMin)
        assertEquals("12", f.dep.gate)
        assertEquals("AMS", f.arr.airport!!.iata)
        val s = SavedFlight("1", "BA 430", from = "EGLL", to = "EHAM", date = "2027-03-10").merge(f)
        assertEquals("A20N", s.aircraftType)
        assertEquals(25, s.delayMin)
        assertFalse(s.isPast(Instant.parse("2027-03-10T13:50:00Z")))
        assertTrue(s.isPast(Instant.parse("2027-03-10T15:50:00Z")))
    }

    @Test
    fun `ticket times respect time zones and midnight`() {
        val t = { x: String -> java.time.LocalTime.parse(x) }
        val f = SavedFlight("1", "BA 430", from = "EGLL", to = "EHAM", date = "2027-03-10")
        val a = dir.airport("LHR")!!
        val b = dir.airport("AMS")!!
        val r = AppModel.ticketTimes(f, a, b, t("09:40"), t("13:00"))
        assertEquals(140, AppModel.minutes(r))
        val night = AppModel.ticketTimes(f, a, b, t("23:30"), t("02:50"))
        assertEquals(140, AppModel.minutes(night))
        val late = AppModel.ticketTimes(r, a, b, t("22:00"), null)
        assertEquals("2027-03-11T12:00:00Z", Instant.ofEpochSecond(late.arrUtc!!).toString())
        assertNull(AppModel.ticketTimes(f, a, b, t("09:40"), null).arrUtc)
    }

    @Test
    fun `weighted punctuality`() {
        val r =
            Json.parseToJsonElement(
                    """[{"numConsideredFlights":30,"medianDelay":"00:10:00","numFlightsDelayedBrackets":[{"delayedFrom":"-00:15:00","num":20},{"delayedFrom":"00:15:00","num":10}]},
            {"numConsideredFlights":10,"medianDelay":"-00:10:00","numFlightsDelayedBrackets":[{"num":10}]},{"numConsideredFlights":0,"medianDelay":"05:00:00"}]"""
                )
                .list
        val p = Schedules.punctuality(r)!!
        assertEquals(5, p.medianMin)
        assertEquals(40, p.flights)
        assertEquals(75, p.onTimePct)
        assertEquals(25, p.latePct)
        assertEquals(1500, Schedules.minutes("1.01:00:00"))
        assertNull(Schedules.punctuality(emptyList()))
    }

    @Test
    fun `duffel offers`() {
        val carrier = """{"name":"British Airways","iata_code":"BA","icao_code":"BAW"}"""
        val o =
            """{"id":"X","total_amount":"%s","total_currency":"EUR","live_mode":false,"owner":$carrier,"slices":[{"duration":"PT2H20M","segments":[{"origin":{"iata_code":"LHR"},"destination":{"iata_code":"AMS"},"departing_at":"2027-03-10T09:40:00","arriving_at":"2027-03-10T13:00:00","marketing_carrier":$carrier,"operating_carrier":{"name":"KLM"},"marketing_carrier_flight_number":"430"}]}]}"""
        val f =
            Fares.parse(
                Json.parseToJsonElement(
                    """{"data":{"offers":[${o.format("120.50")},${o.format("89.90")}]}}"""
                ),
                dir,
            )
        assertEquals(89.9, f[0].amount, 0.001)
        assertFalse(f[0].live)
        assertEquals(140, f[0].slices[0].minutes)
        assertEquals("KLM", f[0].slices[0].segments[0].operatedBy)
    }
}
