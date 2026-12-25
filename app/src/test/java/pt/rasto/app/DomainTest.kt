package pt.rasto.app

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test
import pt.rasto.app.domain.*

class DomainTest {
    private val opo = LatLon(41.248, -8.681)
    private val bru = LatLon(50.901, 4.484)

    @Test
    fun distances() {
        assertEquals(1473.0, Geo.distanceKm(opo, bru), 15.0)
        assertEquals(opo.lat, Geo.along(opo, bru, 0.0).lat, 1e-6)
        assertEquals(bru.lon, Geo.along(opo, bru, 1.0).lon, 1e-6)
        val pacific = Geo.greatCircle(LatLon(35.5, 139.8), LatLon(37.6, -122.4))
        assertTrue(pacific.zipWithNext().all { (a, b) -> kotlin.math.abs(a.lon - b.lon) < 20 })
        val p = Geo.project(opo, 0.0, 480.0, 3600.0)
        assertEquals(480 * 1.852, Geo.distanceKm(opo, p), 0.5)
        assertTrue(p.lat > opo.lat)
    }

    @Test
    fun night() {
        val noonDec = Geo.night(Instant.parse("2026-12-21T12:00:00Z"))
        assertFalse(Geo.inside(LatLon(0.0, 0.0), noonDec))
        assertTrue(Geo.inside(LatLon(0.0, 179.0), noonDec))
        assertTrue(Geo.inside(LatLon(80.0, 0.0), noonDec))
        val junNight = Geo.night(Instant.parse("2026-06-21T00:00:00Z"))
        assertTrue(Geo.inside(LatLon(0.0, 0.0), junNight))
        assertTrue(Geo.inside(LatLon(-80.0, 90.0), junNight))
        assertFalse(Geo.inside(LatLon(80.0, 0.0), junNight))
    }

    @Test
    fun `flight numbers`() {
        assertEquals("BA 430", FlightNumber.parse("ba430").toString())
        assertEquals("BAW 430", FlightNumber.parse("BAW 430").toString())
        assertEquals("U2 7654", FlightNumber.parse("U2 7654").toString())
        assertEquals("FR 12", FlightNumber.parse("FR0012").toString())
        assertNull(FlightNumber.parse("hello"))
        assertNull(FlightNumber.parse(""))
    }

    @Test
    fun turbulence() {
        val calm =
            Layer(9200.0, 30.0, 270.0, -45.0, 300.0) to Layer(11800.0, 34.0, 272.0, -56.0, 200.0)
        val jet =
            Layer(9200.0, 25.0, 250.0, -45.0, 300.0) to Layer(11800.0, 75.0, 280.0, -60.0, 200.0)
        assertEquals(Bump.SMOOTH, Turbulence.cruise(calm.first, calm.second))
        assertTrue(Turbulence.cruise(jet.first, jet.second) >= Bump.MODERATE)
        assertEquals(Bump.MODERATE, Turbulence.nearGround(36.0, 0.0))
        assertEquals(Bump.SMOOTH, Turbulence.nearGround(10.0, 100.0))
        assertEquals(Extent.BRIEF, Turbulence.extent(List(5) { Bump.SMOOTH }))
        assertEquals(Extent.MOST, Turbulence.extent(List(5) { Bump.LIGHT }))
    }

    @Test
    fun cabins() {
        val a320 = Cabin.of("A20N")!!
        assertEquals(12 to 5, a320.locate("12f"))
        assertNull(a320.locate("12K"))
        assertNull(a320.locate("99A"))
        assertEquals(SeatKind.WINDOW, a320.kind(0))
        assertEquals(SeatKind.AISLE, a320.kind(2))
        assertEquals(SeatKind.AISLE, a320.kind(3))
        assertEquals(SeatKind.MIDDLE, a320.kind(4))
        val b777 = Cabin.of("B77W")!!
        assertEquals(b777.abreast, b777.letters.size)
        assertEquals("A21N", Cabin.typeFromModel("Airbus A321 NEO"))
        assertEquals("B738", Cabin.typeFromModel("Boeing 737-800 (winglets)"))
        assertEquals("A320", Cabin.typeFromModel("Airbus A320 (sharklets)"))
        assertEquals("B78X", Cabin.typeFromModel("Boeing 787-10"))
        assertEquals("B789", Cabin.typeFromModel("Boeing 787-9"))
        assertEquals("E195", Cabin.typeFromModel("Embraer 195"))
        assertEquals("B748", Cabin.typeFromModel("Boeing 747-8"))
        assertEquals("B744", Cabin.typeFromModel("Boeing 747-400"))
        assertEquals("B753", Cabin.typeFromModel("Boeing 757-300"))
        assertEquals("A338", Cabin.typeFromModel("Airbus A330-800 NEO"))
        assertEquals("AT45", Cabin.typeFromModel("ATR 42-500"))
        assertEquals("CRJ7", Cabin.typeFromModel("Bombardier CRJ700"))
    }

    @Test
    fun `every cabin is consistent`() =
        listOf("A320", "BCS3", "B763", "A332", "A359", "B77W", "E190", "AT76").forEach { t ->
            val c = Cabin.of(t)!!
            assertEquals(t, c.abreast, c.letters.size)
            assertTrue(c.exits.all { it <= c.rows })
        }
}
