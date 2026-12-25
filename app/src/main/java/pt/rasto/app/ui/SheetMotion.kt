package pt.rasto.app.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.*
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal enum class SheetLevel {
    Expanded,
    Middle,
    Hidden,
}

internal data class SheetStops(val top: Float, val middle: Float, val bottom: Float) {
    operator fun get(level: SheetLevel) =
        when (level) {
            SheetLevel.Expanded -> top
            SheetLevel.Middle -> middle
            SheetLevel.Hidden -> bottom
        }

    fun destination(y: Float, velocity: Float, threshold: Float): SheetLevel {
        // A short flick moves to the next stop. A long drag can pass the middle in one go.
        val projected = (y + velocity * .12f).coerceIn(top, bottom)
        return when {
            velocity > threshold && y > middle -> SheetLevel.Hidden
            velocity < -threshold && y < middle -> SheetLevel.Expanded
            velocity > threshold && y < middle -> SheetLevel.Middle
            velocity < -threshold && y > middle -> SheetLevel.Middle
            else -> SheetLevel.entries.minBy { abs(get(it) - projected) }
        }
    }
}

/** Update the position synchronously for pointer events. Only settling needs an animation job. */
@Stable
internal class SheetMotion(
    private val scope: CoroutineScope,
    private var stops: SheetStops,
    initial: SheetLevel,
) {
    var level by mutableStateOf(initial)
        private set

    var y by mutableFloatStateOf(stops[initial])
        private set

    private var animation: Job? = null

    fun resize(next: SheetStops) {
        if (stops == next) return
        animation?.cancel()
        stops = next
        y = stops[level]
    }

    fun drag(delta: Float): Float {
        val old = y
        val next = (old + delta).coerceIn(stops.top, stops.bottom)
        if (next != old) {
            animation?.cancel()
            animation = null
            y = next
        }
        return next - old
    }

    fun settle(velocity: Float, threshold: Float) =
        move(stops.destination(y, velocity, threshold), velocity)

    fun move(to: SheetLevel, velocity: Float = 0f) {
        animation?.cancel()
        level = to
        val end = stops[to]
        if (y == end) return
        animation = scope.launch {
            animate(
                y,
                end,
                velocity,
                spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow),
            ) { value, _ ->
                y = value.coerceIn(stops.top, stops.bottom)
            }
        }
    }
}
