package pt.rasto.app.domain

import kotlin.math.*

enum class Bump {
    SMOOTH,
    LIGHT,
    MODERATE,
    STRONG,
}

/** How much of the flight is bumpy. */
enum class Extent {
    BRIEF,
    PARTS,
    MOST,
}

data class Layer(
    val heightM: Double,
    val speedMs: Double,
    val dirDeg: Double,
    val tempC: Double,
    val pressure: Double,
)

/**
 * Clear-air turbulence estimate. Combines the vertical wind shear with the stability of the air
 * (Richardson number). It is an indicator, not an operational product.
 */
object Turbulence {
    private const val KT_PER_1000FT = 592.48 // 1 s^-1 in knots per 1000 ft

    fun shear(a: Layer, b: Layer): Double {
        fun uv(l: Layer) =
            Math.toRadians(l.dirDeg).let { -l.speedMs * sin(it) to -l.speedMs * cos(it) }
        val (u1, v1) = uv(a)
        val (u2, v2) = uv(b)
        val dz = abs(b.heightM - a.heightM).coerceAtLeast(1.0)
        return hypot(u2 - u1, v2 - v1) / dz
    }

    fun richardson(a: Layer, b: Layer): Double {
        val (lo, hi) = if (a.heightM < b.heightM) a to b else b to a
        fun theta(l: Layer) = (l.tempC + 273.15) * (1000 / l.pressure).pow(0.286)
        val dz = (hi.heightM - lo.heightM).coerceAtLeast(1.0)
        val n2 = 9.81 / ((theta(lo) + theta(hi)) / 2) * (theta(hi) - theta(lo)) / dz
        return n2 / shear(a, b).pow(2).coerceAtLeast(1e-9)
    }

    fun cruise(a: Layer, b: Layer): Bump {
        val kt = shear(a, b) * KT_PER_1000FT
        val ri = richardson(a, b)
        return when {
            kt >= 9 && ri < 1 -> Bump.STRONG
            kt >= 6 || (kt >= 4.5 && ri < 1) -> Bump.MODERATE
            kt >= 3.5 || (kt >= 2.5 && ri < 2) -> Bump.LIGHT
            else -> Bump.SMOOTH
        }
    }

    /**
     * Takeoff and landing: gusts near the ground and the energy available for thunderstorms count.
     */
    fun nearGround(gustKt: Double, cape: Double): Bump =
        when {
            gustKt >= 50 || cape >= 2500 -> Bump.STRONG
            gustKt >= 35 || cape >= 1500 -> Bump.MODERATE
            gustKt >= 22 || cape >= 700 -> Bump.LIGHT
            else -> Bump.SMOOTH
        }

    fun extent(points: List<Bump>): Extent {
        val share = points.count { it >= Bump.LIGHT } / points.size.coerceAtLeast(1).toDouble()
        return when {
            share > 0.6 -> Extent.MOST
            share > 0.25 -> Extent.PARTS
            else -> Extent.BRIEF
        }
    }
}
