package pt.rasto.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.DisplayMetrics
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.maplibre.android.maps.Style
import pt.rasto.app.R
import pt.rasto.app.Strings
import pt.rasto.app.data.Livery
import pt.rasto.app.domain.Airframe

private fun Context.picture(path: String): Bitmap =
    assets.open(path).use { BitmapFactory.decodeStream(it) }

/** MapLibre uses bitmap density to convert the texture width to 64 dp. */
private fun Bitmap.asTexture() = apply { density = DisplayMetrics.DENSITY_DEFAULT * width / 64 }

/** An aircraft of this [type], such as "Airbus A320neo", in the colours of the livery. */
@Composable
internal fun SideView(livery: Livery, type: String, airline: String?) {
    val context = LocalContext.current
    val picture = remember(livery.side) { context.picture(livery.side).asImageBitmap() }
    Image(
        picture,
        contentDescription =
            if (livery.airline != null && airline != null)
                Strings[R.string.aircraft_livery, type, airline]
            else Strings[R.string.aircraft_profile, type],
        modifier =
            Modifier.fillMaxWidth()
                .padding(vertical = 6.dp)
                .heightIn(max = 160.dp)
                .aspectRatio(3.2f),
    )
    if (!livery.exact)
        Note(Strings[R.string.aircraft_closest, Airframe.names.getValue(livery.model)])
    if (livery.airline == null) Note(Strings[R.string.aircraft_neutral])
}

/** The textures of the map: the generic ones and those of the liveries in view. */
internal class RadarTextures(private val context: Context) {
    private val loaded = HashSet<String>()

    fun generic(): Map<String, Bitmap> =
        RadarImage.entries.associate {
            it.name to BitmapFactory.decodeResource(context.resources, it.asset).asTexture()
        }

    /** Decodes those of [wanted] that the map does not have yet. */
    fun missing(wanted: Set<Livery>): Map<String, Bitmap> =
        wanted
            .filter { it.name !in loaded }
            .associate { it.name to context.picture(it.top).asTexture() }

    /** Gives them to the map, and takes back the ones out of view when there are too many. */
    fun show(style: Style, new: Map<String, Bitmap>, wanted: Set<Livery>) {
        if (loaded.size + new.size > LIMIT) {
            val names = wanted.mapTo(HashSet()) { it.name }
            loaded
                .filter { it !in names }
                .forEach {
                    style.removeImage(it)
                    loaded -= it
                }
        }
        new.forEach { (name, bitmap) -> style.addImage(name, bitmap) }
        loaded += new.keys
    }

    private companion object {
        /** Each texture takes about 150 KB of memory. */
        const val LIMIT = 200
    }
}

/** For aircraft whose type is unknown or has no picture of its own. */
internal enum class RadarImage(@DrawableRes val asset: Int) {
    Jet(R.drawable.radar_jet),
    Heavy(R.drawable.radar_heavy),
    Prop(R.drawable.radar_prop),
    Light(R.drawable.radar_light);

    companion object {
        fun forType(type: String?) =
            when (type) {
                "A388",
                "A342",
                "A343",
                "A345",
                "A346",
                "B741",
                "B742",
                "B743",
                "B744",
                "B748",
                "B74S",
                "BLCF" -> Heavy
                "AT43",
                "AT45",
                "AT46",
                "AT72",
                "AT73",
                "AT75",
                "AT76",
                "DH8A",
                "DH8B",
                "DH8C",
                "DH8D",
                "SF34",
                "F50",
                "B350",
                "BE20" -> Prop
                "C150",
                "C152",
                "C172",
                "C182",
                "C206",
                "C208",
                "P28A",
                "PA28",
                "SR20",
                "SR22",
                "DA40",
                "PC12" -> Light
                else -> Jet
            }
    }
}
