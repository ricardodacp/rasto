package pt.rasto.app.ui

import androidx.compose.ui.graphics.Color
import java.text.NumberFormat
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale
import pt.rasto.app.R
import pt.rasto.app.Strings
import pt.rasto.app.data.*
import pt.rasto.app.domain.*

private fun formatter(pattern: String) = DateTimeFormatter.ofPattern(pattern, Strings.locale)

private val hm = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

fun Instant?.clock(zone: ZoneId): String = this?.atZone(zone)?.format(hm) ?: "--:--"

fun Long?.clock(zone: ZoneId): String = this?.let(Instant::ofEpochSecond).clock(zone)

fun LocalDateTime.clock(): String = format(hm)

fun LocalDate.long(): String = format(formatter("d MMM yyyy")).replace(".", "")

fun LocalDate.short(): String = format(formatter("EEE, d MMM")).replace(".", "")

fun Int.asDuration(): String =
    if (this < 60) "$this min"
    else
        "${this / 60} h" +
            (if (this % 60 > 0) " ${(this % 60).toString().padStart(2, '0')}" else "")

fun Number.grouped(): String = NumberFormat.getIntegerInstance(Strings.locale).format(this)

fun money(amount: Double, currency: String): String =
    NumberFormat.getCurrencyInstance(Strings.locale)
        .apply { runCatching { this.currency = Currency.getInstance(currency) } }
        .format(amount)

fun countdown(f: SavedFlight, now: Instant): String {
    val d = f.departs
    val a = f.arrives
    if (f.status == "Canceled") return Strings[R.string.flight_cancelled]
    if (d == null) {
        val days =
            Duration.between(LocalDate.now().atStartOfDay(), f.localDate.atStartOfDay()).toDays()
        return when {
            days < 0 -> Strings[R.string.flight_on, f.localDate.long()]
            days == 0L -> Strings[R.string.today]
            days == 1L -> Strings[R.string.tomorrow]
            else -> Strings.plural(R.plurals.days_left, days.toInt(), days)
        }
    }
    fun span(x: Duration) =
        when {
            x.toDays() > 0 ->
                "${x.toDays()} d" + (if (x.toHours() % 24 > 0) " ${x.toHours() % 24} h" else "")
            x.toHours() > 0 -> "${x.toHours()} h ${x.toMinutes() % 60} min"
            else -> "${x.toMinutes()} min"
        }
    return when {
        now < d -> Strings[R.string.departs_in, span(Duration.between(now, d))]
        a != null && now < a -> Strings[R.string.arrives_in, span(Duration.between(now, a))]
        a != null && Duration.between(a, now).toDays() >= 2 ->
            Strings[R.string.flight_on, f.localDate.long()]
        a != null -> Strings[R.string.landed_ago, span(Duration.between(a, now))]
        else -> Strings[R.string.departed]
    }
}

/** What the ticket leads with: that it is flying, once seen in the air, or else the schedule. */
fun headline(f: SavedFlight, flying: LiveAircraft?, now: Instant): String {
    val scheduled =
        f.departs.let { it != null && it <= now } && f.arrives.let { it != null && now < it }
    return if (flying == null || scheduled) countdown(f, now) else Strings[R.string.status_en_route]
}

/** How far [p] is from [to], and for how long at its present speed. */
fun distanceLeft(p: LiveAircraft, to: Airport): String? {
    val speed = p.speedKt?.takeIf { !p.onGround && it > 100 } ?: return null
    val km = Geo.distanceKm(p.pos, to.pos)
    return Strings[
        R.string.distance_left,
        km.grouped(),
        (km / (speed * Geo.KM_PER_NM) * 60).toInt().asDuration()]
}

fun statusColor(f: SavedFlight): Color =
    when {
        f.status in setOf("Canceled", "Diverted") -> Hue.bad
        (f.delayMin ?: 0) >= 15 || f.status == "Delayed" -> Hue.warn
        f.checkedAt == null -> Hue.muted
        else -> Hue.good
    }

fun statusText(f: SavedFlight): String =
    when {
        f.checkedAt == null ->
            if (f.depUtc == null) Strings[R.string.time_unconfirmed]
            else Strings[R.string.on_schedule]
        f.status == "Canceled" || f.status == "Diverted" -> Schedules.label(f.status)
        (f.delayMin ?: 0) >= 5 -> Strings[R.string.delayed_by, f.delayMin!!.asDuration()]
        else -> Schedules.label(f.status)
    }

val Bump.color
    get() =
        when (this) {
            Bump.SMOOTH -> Hue.good
            Bump.LIGHT -> Hue.sky
            Bump.MODERATE -> Hue.warn
            Bump.STRONG -> Hue.bad
        }

val Bump.label
    get() =
        when (this) {
            Bump.SMOOTH -> Strings[R.string.bump_smooth]
            Bump.LIGHT -> Strings[R.string.bump_light]
            Bump.MODERATE -> Strings[R.string.bump_moderate]
            Bump.STRONG -> Strings[R.string.bump_strong]
        }

val SeatKind.label
    get() =
        when (this) {
            SeatKind.WINDOW -> Strings[R.string.seat_window]
            SeatKind.AISLE -> Strings[R.string.seat_aisle]
            SeatKind.MIDDLE -> Strings[R.string.seat_middle]
        }

/** One sentence about the whole flight: the worst level and how long the bumps last. */
fun outlook(points: List<Bump>): String {
    val worst = points.maxOrNull() ?: return Strings[R.string.no_data]
    val extent =
        when (Turbulence.extent(points)) {
            Extent.MOST -> Strings[R.string.extent_most]
            Extent.PARTS -> Strings[R.string.extent_parts]
            Extent.BRIEF -> Strings[R.string.extent_brief]
        }
    return when (worst) {
        Bump.SMOOTH -> Strings[R.string.outlook_smooth]
        Bump.LIGHT -> Strings[R.string.outlook_light, extent]
        Bump.MODERATE -> Strings[R.string.outlook_moderate, extent]
        Bump.STRONG -> Strings[R.string.outlook_strong, extent]
    }
}

fun medianText(minutes: Int): String =
    when {
        minutes < 0 -> Strings[R.string.median_early, (-minutes).asDuration()]
        minutes > 0 -> Strings[R.string.median_late, minutes.asDuration()]
        else -> Strings[R.string.on_time]
    }
