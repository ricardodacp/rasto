package pt.rasto.app

import java.io.File
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.rasto.app.data.*
import pt.rasto.app.domain.*

/** Uses the real services. Runs only with RASTO_LIVE=1, because it depends on the network. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LiveServicesTest {
    private val dir = Directory { File("src/main/assets/$it").inputStream() }
    private val live = Live(dir)
    private val weather = Weather(dir)

    @Before fun only() = assumeTrue(System.getenv("RASTO_LIVE") == "1")

    @Test
    fun radar() = runBlocking {
        val c = LatLon(51.47, -0.45)
        val near = live.inView(c, Bounds(50.5, -2.0, 52.4, 1.1))
        println("near: ${near.aircraft.size} from ${near.source}")
        assertFalse(near.wide)
        assertTrue(near.aircraft.isNotEmpty())
        val world = live.world()
        println("world: ${world.aircraft.size}")
        assertTrue(world.aircraft.size > 1000)
        val a =
            near.aircraft
                .filter { !it.onGround && it.callsign.isNotBlank() }
                .maxBy { it.altFt ?: 0 }
        println(
            "${a.callsign} ${a.type} route=${live.route(a.callsign)?.let { "${it.from?.iata}-${it.to?.iata}" }} aircraft=${live.aircraft(a.hex)?.model} trail=${runCatching { live.trail(a.hex)?.points?.size }}"
        )
    }

    @Test
    fun `route of a flight number`() = runBlocking {
        val r = live.route("BA430")!!
        assertEquals("LHR", r.from!!.iata)
        assertEquals("AMS", r.to!!.iata)
        assertEquals("BA430", r.iataNumber)
    }

    @Test
    fun `route of a callsign padded with zeros`() = runBlocking {
        val r = live.route("EVA088")!!
        println("EVA088 ${r.iataNumber} ${r.from?.iata}-${r.to?.iata}")
        assertEquals("EVA", r.airline!!.icao)
        assertNotNull(r.from)
        assertNotNull(r.to)
    }

    @Test
    fun airports() = runBlocking {
        val s = weather.airportStatuses()
        println(s.groupingBy { it.severity }.eachCount())
        println(s.take(4).map { "${it.airport.iata}: ${it.title} ${it.lines}" })
        assertTrue(s.count { it.metar != null } > 60)
        assertTrue(weather.radarTiles()!!.startsWith("https://"))
        assertNotNull(weather.taf("EGLL"))
    }

    @Test
    fun turbulence() = runBlocking {
        val lhr = dir.airport("LHR")!!.pos
        val ams = dir.airport("AMS")!!.pos
        val jfk = dir.airport("JFK")!!.pos
        val t = weather.turbulence(lhr, ams, Instant.now().plusSeconds(86400), 80)!!
        println("LHR-AMS ${t.points.map { it.bump.ordinal }}")
        assertTrue(t.points.size >= 6)
        val l = weather.turbulence(lhr, jfk, Instant.now().plusSeconds(86400), 480)!!
        println("LHR-JFK ${l.points.map { it.bump.ordinal }}")
        assertNull(weather.turbulence(lhr, ams, Instant.now().plusSeconds(51L * 86400), 140))
    }
}
