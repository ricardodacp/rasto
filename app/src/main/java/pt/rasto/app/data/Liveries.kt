package pt.rasto.app.data

import java.io.InputStream
import pt.rasto.app.domain.Airframe

/**
 * A picture of an aircraft: its [model] in the colours of [airline], an ICAO code, or in neutral
 * ones when there is none. [exact] tells whether the model is the one asked for or its closest
 * relative.
 */
data class Livery(val model: String, val airline: String?, val exact: Boolean, val name: String) {
    val side
        get() = "liveries/side/$name.webp"

    val top
        get() = "liveries/top/$name.webp"
}

/** The aircraft pictures bundled with the app, built by tools/build_liveries.py. */
class Liveries(private val open: (String) -> InputStream) {
    /** Livery by model and airline. */
    private val index: Map<Pair<String, String>, String> by lazy {
        open("liveries/index.tsv").bufferedReader().useLines { lines ->
            buildMap {
                lines.filter(String::isNotBlank).forEach { l ->
                    val (model, livery, airlines) = l.split('\t')
                    airlines.split(' ').forEach { put(model to it, livery) }
                }
            }
        }
    }

    /**
     * The picture for a type flown by the first of the [airlines] whose livery is known, even on a
     * close relative of the type. Null when there is no picture of anything like that type.
     */
    fun of(type: String?, vararg airlines: String?): Livery? {
        val models = Airframe.models(type)
        val exact = Airframe.exact(type)
        for (airline in airlines) {
            if (airline.isNullOrBlank()) continue
            for (model in models) {
                val livery = index[model to airline] ?: continue
                return Livery(model, airline, model == exact, "$model-$livery")
            }
        }
        return models.firstOrNull()?.let { Livery(it, null, it == exact, "$it-neutral") }
    }

    companion object {
        /** The airline in a callsign such as TAP123, but not in a registration such as CSTNG. */
        fun operator(callsign: String?): String? =
            callsign?.trim()?.takeIf { Regex("[A-Z]{3}\\d.*").matches(it) }?.take(3)
    }
}
