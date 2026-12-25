package pt.rasto.app.domain

enum class SeatKind {
    WINDOW,
    AISLE,
    MIDDLE,
}

/** Typical layout of an aircraft type. Airlines configure their own, so it is only a guide. */
data class Cabin(
    val name: String,
    val rows: Int,
    val groups: List<Int>,
    val frontRows: Int,
    val exits: List<Int>,
    val engines: Int = 2,
    val rearEngines: Boolean = false,
) {
    val abreast
        get() = groups.sum()

    val letters: List<Char>
        get() =
            when (abreast) {
                4 -> "ACDF"
                5 -> "ACDEF"
                6 -> "ABCDEF"
                7 -> "ACDEFHK"
                8 -> "ACDEFGHK"
                9 -> "ABCDEFGHK"
                10 -> "ABCDEFGHJK"
                else -> "ABCDEFGHJK".take(abreast)
            }.toList()

    /** Row and column (from 0) of the seat, or null when this cabin does not have it. */
    fun locate(seat: String): Pair<Int, Int>? {
        val m = Regex("^(\\d{1,2})([A-K])$").find(seat.trim().uppercase()) ?: return null
        val col = letters.indexOf(m.groupValues[2][0])
        val row = m.groupValues[1].toInt()
        return if (col >= 0 && row in 1..rows) row to col else null
    }

    fun kind(col: Int): SeatKind {
        var start = 0
        groups.forEachIndexed { i, g ->
            if (col < start + g) {
                val window = (i == 0 && col == 0) || (i == groups.lastIndex && col == abreast - 1)
                val aisle =
                    (col == start && i > 0) || (col == start + g - 1 && i < groups.lastIndex)
                return if (window) SeatKind.WINDOW
                else if (aisle) SeatKind.AISLE else SeatKind.MIDDLE
            }
            start += g
        }
        return SeatKind.MIDDLE
    }

    companion object {
        private val G33 = listOf(3, 3)
        private val types =
            mapOf(
                "A318" to Cabin("Airbus A318", 22, G33, 2, listOf(10)),
                "A319" to Cabin("Airbus A319", 25, G33, 3, listOf(10)),
                "A320" to Cabin("Airbus A320", 30, G33, 4, listOf(11, 12)),
                "A20N" to Cabin("Airbus A320neo", 30, G33, 4, listOf(11, 12)),
                "A321" to Cabin("Airbus A321", 36, G33, 5, listOf(11, 25)),
                "A21N" to Cabin("Airbus A321neo", 38, G33, 5, listOf(17, 18, 27)),
                "A19N" to Cabin("Airbus A319neo", 25, G33, 3, listOf(10)),
                "BCS1" to Cabin("Airbus A220-100", 25, listOf(2, 3), 3, listOf(10)),
                "BCS3" to Cabin("Airbus A220-300", 29, listOf(2, 3), 3, listOf(12, 13)),
                "B737" to Cabin("Boeing 737-700", 24, G33, 3, listOf(11)),
                "B738" to Cabin("Boeing 737-800", 32, G33, 4, listOf(16, 17)),
                "B739" to Cabin("Boeing 737-900", 34, G33, 5, listOf(15, 16)),
                "B38M" to Cabin("Boeing 737 MAX 8", 32, G33, 4, listOf(16, 17)),
                "B39M" to Cabin("Boeing 737 MAX 9", 35, G33, 5, listOf(15, 16)),
                "B752" to Cabin("Boeing 757-200", 38, G33, 5, listOf(10, 26)),
                "B763" to Cabin("Boeing 767-300", 40, listOf(2, 3, 2), 6, listOf(13, 26)),
                "A332" to Cabin("Airbus A330-200", 42, listOf(2, 4, 2), 6, listOf(13, 28)),
                "A333" to Cabin("Airbus A330-300", 46, listOf(2, 4, 2), 7, listOf(14, 31)),
                "A339" to Cabin("Airbus A330-900neo", 46, listOf(2, 4, 2), 8, listOf(14, 31)),
                "A343" to Cabin("Airbus A340-300", 46, listOf(2, 4, 2), 7, listOf(14, 31), 4),
                "A359" to Cabin("Airbus A350-900", 45, listOf(3, 3, 3), 9, listOf(18, 32)),
                "A35K" to Cabin("Airbus A350-1000", 52, listOf(3, 3, 3), 11, listOf(20, 38)),
                "A388" to Cabin("Airbus A380-800", 60, listOf(3, 4, 3), 0, listOf(14, 28, 44), 4),
                "B788" to Cabin("Boeing 787-8", 38, listOf(3, 3, 3), 7, listOf(15, 27)),
                "B789" to Cabin("Boeing 787-9", 43, listOf(3, 3, 3), 8, listOf(16, 30)),
                "B78X" to Cabin("Boeing 787-10", 48, listOf(3, 3, 3), 9, listOf(17, 34)),
                "B772" to Cabin("Boeing 777-200", 44, listOf(3, 4, 3), 9, listOf(17, 31)),
                "B77W" to Cabin("Boeing 777-300ER", 52, listOf(3, 4, 3), 10, listOf(19, 36)),
                "B744" to Cabin("Boeing 747-400", 60, listOf(3, 4, 3), 8, listOf(18, 34, 46), 4),
                "E170" to Cabin("Embraer E170", 19, listOf(2, 2), 3, listOf(9)),
                "E75L" to Cabin("Embraer E175", 20, listOf(2, 2), 3, listOf(11)),
                "E190" to Cabin("Embraer E190", 26, listOf(2, 2), 3, listOf(12)),
                "E195" to Cabin("Embraer E195", 30, listOf(2, 2), 3, listOf(13, 14)),
                "E290" to Cabin("Embraer E190-E2", 26, listOf(2, 2), 3, listOf(12)),
                "E295" to Cabin("Embraer E195-E2", 33, listOf(2, 2), 4, listOf(14, 15)),
                "CRJ9" to
                    Cabin("Bombardier CRJ900", 22, listOf(2, 2), 3, listOf(12), rearEngines = true),
                "AT76" to Cabin("ATR 72-600", 18, listOf(2, 2), 0, listOf(1)),
                "DH8D" to Cabin("Dash 8 Q400", 20, listOf(2, 2), 0, listOf(1)),
            )

        /** Known types, by name, to choose by hand. */
        val all: List<Pair<String, String>>
            get() = types.map { it.key to it.value.name }.sortedBy { it.second }

        fun of(icaoType: String?) = types[icaoType?.uppercase()]

        /** The cabin of the type or, when Rasto does not have it, of a very close relative. */
        fun like(icaoType: String?) = of(icaoType) ?: of(relatives[icaoType?.uppercase()])

        private val relatives =
            mapOf(
                "A338" to "A332",
                "AT45" to "AT76",
                "B748" to "B744",
                "B753" to "B752",
                "B764" to "B763",
                "CRJ2" to "CRJ9",
                "CRJ7" to "CRJ9",
                "CRJX" to "CRJ9",
            )

        /**
         * Turns descriptions such as "Airbus A320 NEO" or "Boeing 737-800" into the ICAO type code.
         */
        fun typeFromModel(model: String?): String? {
            val s = model?.uppercase()?.replace(Regex("[^A-Z0-9]"), "") ?: return null
            if (s in types) return s
            val neo = "NEO" in s || Regex("A3(19|20|21)\\d*N").containsMatchIn(s)
            return when {
                "A220300" in s || "CS300" in s -> "BCS3"
                "A220" in s || "CS100" in s -> "BCS1"
                "A318" in s -> "A318"
                "A319" in s -> if (neo) "A19N" else "A319"
                "A320" in s -> if (neo) "A20N" else "A320"
                "A321" in s -> if (neo) "A21N" else "A321"
                "A330900" in s || ("A330" in s && neo && "A330800" !in s) -> "A339"
                "A330300" in s -> "A333"
                "A330800" in s -> "A338"
                "A330" in s -> "A332"
                "A340" in s -> "A343"
                "A3501000" in s -> "A35K"
                "A350" in s -> "A359"
                "A380" in s -> "A388"
                "737MAX9" in s || "7379MAX" in s -> "B39M"
                "737MAX" in s || "7378MAX" in s -> "B38M"
                "737900" in s -> "B739"
                "737800" in s -> "B738"
                "737700" in s || "737" in s -> "B737"
                "757300" in s -> "B753"
                "757" in s -> "B752"
                "767400" in s -> "B764"
                "767" in s -> "B763"
                "78710" in s -> "B78X"
                "7879" in s -> "B789"
                "787" in s -> "B788"
                "777300" in s -> "B77W"
                "777" in s -> "B772"
                "7478" in s -> "B748"
                "747" in s -> "B744"
                "195E2" in s || "E295" in s -> "E295"
                "190E2" in s || "E290" in s -> "E290"
                "E145" in s || "ERJ145" in s || "EMBRAER145" in s -> "E145"
                "195" in s -> "E195"
                "190" in s -> "E190"
                "175" in s -> "E75L"
                "170" in s -> "E170"
                "CRJ1000" in s -> "CRJX"
                "CRJ700" in s -> "CRJ7"
                "CRJ200" in s -> "CRJ2"
                "CRJ" in s -> "CRJ9"
                "ATR42" in s -> "AT45"
                "ATR" in s -> "AT76"
                "Q400" in s || "DASH8" in s || "DHC8" in s -> "DH8D"
                else -> null
            }
        }
    }
}
