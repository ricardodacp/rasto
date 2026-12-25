package pt.rasto.app

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import pt.rasto.app.data.*

/** Dependencies shared by the interface and the background checks. */
class Core(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val dir = Directory { context.assets.open(it) }
    val liveries = Liveries { context.assets.open(it) }
    val store = Store(context, scope)
    val live = Live(dir)
    val weather = Weather(dir)
    val schedules = Schedules(dir, { store.secret("aerodatabox") }, store::spend)
    val fares = Fares(dir) { store.secret("duffel") }
}

class RastoApp : Application() {
    val core by lazy { Core(this) }

    override fun onCreate() {
        super.onCreate()
        Strings.init(this)
        Http.init(this)
    }
}
