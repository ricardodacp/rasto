package pt.rasto.app.domain

import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.*

data class LatLon(val lat: Double, val lon: Double)

data class Bounds(val south: Double, val west: Double, val north: Double, val east: Double) {
    operator fun contains(p: LatLon) =
        p.lat in south..north &&
            (if (west <= east) p.lon in west..east else p.lon >= west || p.lon <= east)
}

object Geo {
    private const val R = 6371.0088
    const val KM_PER_NM = 1.852

    fun distanceKm(a: LatLon, b: LatLon): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h =
            sin(dLat / 2).pow(2) +
                cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * R * asin(min(1.0, sqrt(h)))
    }

    /** The point at a fraction (0..1) of the shortest path between two points. */
    fun along(a: LatLon, b: LatLon, f: Double): LatLon {
        val d = distanceKm(a, b) / R
        if (d < 1e-9) return a
        val la1 = Math.toRadians(a.lat)
        val lo1 = Math.toRadians(a.lon)
        val la2 = Math.toRadians(b.lat)
        val lo2 = Math.toRadians(b.lon)
        val p = sin((1 - f) * d) / sin(d)
        val q = sin(f * d) / sin(d)
        val x = p * cos(la1) * cos(lo1) + q * cos(la2) * cos(lo2)
        val y = p * cos(la1) * sin(lo1) + q * cos(la2) * sin(lo2)
        val z = p * sin(la1) + q * sin(la2)
        return LatLon(Math.toDegrees(atan2(z, hypot(x, y))), Math.toDegrees(atan2(y, x)))
    }

    /**
     * Geodesic line with continuous longitudes, so it does not cross the whole map at the
     * antimeridian.
     */
    fun greatCircle(a: LatLon, b: LatLon, steps: Int = 64): List<LatLon> =
        unwrap((0..steps).map { along(a, b, it.toDouble() / steps) })

    fun unwrap(points: List<LatLon>): List<LatLon> {
        var shift = 0.0
        return points.mapIndexed { i, p ->
            if (i > 0) {
                val step = p.lon - points[i - 1].lon
                if (step > 180) shift -= 360.0 else if (step < -180) shift += 360.0
            }
            LatLon(p.lat, p.lon + shift)
        }
    }

    /** Estimated position after flying straight for [seconds]. */
    fun project(from: LatLon, trackDeg: Double, speedKt: Double, seconds: Double): LatLon {
        val d = speedKt * KM_PER_NM * seconds / 3600 / R
        val t = Math.toRadians(trackDeg)
        val la = Math.toRadians(from.lat)
        val lat2 = asin(sin(la) * cos(d) + cos(la) * sin(d) * cos(t))
        val lon2 =
            Math.toRadians(from.lon) +
                atan2(sin(t) * sin(d) * cos(la), cos(d) - sin(la) * sin(lat2))
        return LatLon(Math.toDegrees(lat2), (Math.toDegrees(lon2) + 540) % 360 - 180)
    }

    fun inside(p: LatLon, ring: List<LatLon>): Boolean {
        var hit = false
        var j = ring.lastIndex
        for (i in ring.indices) {
            val a = ring[i]
            val b = ring[j]
            if (
                (a.lat > p.lat) != (b.lat > p.lat) &&
                    p.lon < (b.lon - a.lon) * (p.lat - a.lat) / (b.lat - a.lat) + a.lon
            )
                hit = !hit
            j = i
        }
        return hit
    }

    /** Ring that covers the night half of the Earth (within about 1 degree). */
    fun night(at: Instant): List<LatLon> {
        val t = at.atOffset(ZoneOffset.UTC)
        val decl = -23.44 * cos(2 * PI / 365 * (t.dayOfYear + 10))
        val sunLon = 180 - (t.hour * 60 + t.minute) / 4.0
        val tan = tan(Math.toRadians(if (abs(decl) < 0.2) 0.2 else decl))
        val edge =
            (-180..180 step 3).map { lon ->
                LatLon(
                    Math.toDegrees(atan(-cos(Math.toRadians(lon - sunLon)) / tan)),
                    lon.toDouble(),
                )
            }
        val pole = if (decl > 0) -85.0 else 85.0
        return listOf(LatLon(pole, -180.0)) +
            edge +
            listOf(LatLon(pole, 180.0), LatLon(pole, -180.0))
    }
}
