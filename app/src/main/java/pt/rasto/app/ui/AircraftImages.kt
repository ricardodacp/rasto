package pt.rasto.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import pt.rasto.app.R
import pt.rasto.app.Strings
import pt.rasto.app.domain.Cabin

/** Representative airframes in a neutral livery. These are not photos of a registration. */
@DrawableRes
internal fun Cabin.profile(): Int =
    when {
        rearEngines -> R.drawable.profile_regional
        name.startsWith("ATR") || name.startsWith("Dash") -> R.drawable.profile_prop
        name.startsWith("Embraer") -> R.drawable.profile_e190
        name.startsWith("Airbus A330") -> R.drawable.profile_a330
        name.startsWith("Airbus A340") -> R.drawable.profile_a340
        name.startsWith("Boeing 777") -> R.drawable.profile_b777
        name.startsWith("Airbus A380") -> R.drawable.profile_a380
        engines == 4 -> R.drawable.profile_b747
        name.startsWith("Boeing") ->
            if (abreast >= 7) R.drawable.profile_b787 else R.drawable.profile_b737
        abreast >= 7 -> R.drawable.profile_a350
        else -> R.drawable.profile_a320
    }

@Composable
internal fun SideView(cabin: Cabin) {
    Image(
        painterResource(cabin.profile()),
        contentDescription = Strings[R.string.aircraft_profile, cabin.name],
        modifier =
            Modifier.fillMaxWidth()
                .padding(vertical = 6.dp)
                .heightIn(max = 160.dp)
                .aspectRatio(3.2f),
    )
}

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
