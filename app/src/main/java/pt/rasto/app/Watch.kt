package pt.rasto.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import pt.rasto.app.data.*

/** Checks upcoming flights at four moments: 24 h, 6 h, 3 h and 1 h before departure. */
class Watch(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val core = (applicationContext as RastoApp).core
        val now = Instant.now()
        if (core.store.secret("aerodatabox") == null) return Result.success()
        core.store.data.value.flights
            .filter { due(it, now) }
            .forEach { f ->
                runCatching {
                    val i =
                        core.schedules.flight(f.number, f.localDate).let { l ->
                            l.firstOrNull { it.dep.airport?.icao == f.from } ?: l.firstOrNull()
                        } ?: return@forEach
                    val new = f.merge(i)
                    core.store.change(f.id) { it.merge(i) }
                    changes(f, new)
                        .takeIf { it.isNotEmpty() }
                        ?.let { tell(f, it.joinToString(". ")) }
                }
            }
        core.store.flush()
        return Result.success()
    }

    private fun tell(f: SavedFlight, text: String) {
        val c = applicationContext
        if (
            android.os.Build.VERSION.SDK_INT >= 33 &&
                c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
        )
            return
        val nm = NotificationManagerCompat.from(c)
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                Strings[R.string.channel_flight_changes],
                NotificationManager.IMPORTANCE_HIGH,
            )
        )
        nm.notify(
            f.id.hashCode(),
            NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_foreground)
                .setContentTitle(f.number)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(
                    PendingIntent.getActivity(
                        c,
                        0,
                        Intent(c, MainActivity::class.java),
                        PendingIntent.FLAG_IMMUTABLE,
                    )
                )
                .build(),
        )
    }

    companion object {
        private const val CHANNEL = "flight_changes"
        private const val WORK = "flight_checks"
        private val marks = listOf(24, 6, 3, 1)

        fun due(f: SavedFlight, now: Instant): Boolean {
            val d = f.departs ?: return false
            if (now > d || f.status == "Canceled") return false
            val passed =
                marks.lastOrNull { Duration.between(now, d) <= Duration.ofHours(it.toLong()) }
                    ?: return false
            return (f.checkedAt ?: 0) < d.minus(Duration.ofHours(passed.toLong())).epochSecond
        }

        fun changes(a: SavedFlight, b: SavedFlight): List<String> = buildList {
            if (b.status == "Canceled" && a.status != "Canceled")
                add(Strings[R.string.flight_cancelled])
            val d = b.delayMin ?: 0
            if (kotlin.math.abs(d - (a.delayMin ?: 0)) >= 10)
                add(
                    if (d >= 5) Strings[R.string.minutes_late, d]
                    else Strings[R.string.back_on_schedule]
                )
            if (b.depGate != null && b.depGate != a.depGate) add(Strings[R.string.gate, b.depGate])
            if (b.depTerminal != null && a.depTerminal != null && b.depTerminal != a.depTerminal)
                add(Strings[R.string.new_terminal, b.depTerminal])
        }

        fun schedule(c: Context, on: Boolean) =
            WorkManager.getInstance(c).run {
                if (on)
                    enqueueUniquePeriodicWork(
                        WORK,
                        ExistingPeriodicWorkPolicy.UPDATE,
                        PeriodicWorkRequestBuilder<Watch>(30, TimeUnit.MINUTES)
                            .setConstraints(
                                Constraints(requiredNetworkType = NetworkType.CONNECTED)
                            )
                            .build(),
                    )
                else cancelUniqueWork(WORK)
            }
    }
}
