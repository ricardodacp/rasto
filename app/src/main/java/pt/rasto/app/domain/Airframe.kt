package pt.rasto.app.domain

/** The models Rasto has pictures of, and which of them stand in for each ICAO aircraft type. */
object Airframe {
    /** Every picture's model, by ICAO type. */
    val names =
        mapOf(
            "BCS3" to "Airbus A220-300",
            "B712" to "Boeing 717-200",
            "B733" to "Boeing 737-300",
            "B734" to "Boeing 737-400",
            "B735" to "Boeing 737-500",
            "B736" to "Boeing 737-600",
            "B738" to "Boeing 737-800",
            "B739" to "Boeing 737-900",
            "B744" to "Boeing 747-400",
            "B748" to "Boeing 747-8",
            "B752" to "Boeing 757-200",
            "B753" to "Boeing 757-300",
            "B763" to "Boeing 767-300",
            "B772" to "Boeing 777-200",
            "B77L" to "Boeing 777F",
            "B77W" to "Boeing 777-300ER",
            "B788" to "Boeing 787-8",
            "B789" to "Boeing 787-9",
            "A306" to "Airbus A300-600",
            "A310" to "Airbus A310",
            "A319" to "Airbus A319",
            "A320" to "Airbus A320",
            "A321" to "Airbus A321",
            "A332" to "Airbus A330-200",
            "A333" to "Airbus A330-300",
            "A343" to "Airbus A340-300",
            "A345" to "Airbus A340-500",
            "A346" to "Airbus A340-600",
            "A359" to "Airbus A350-900",
            "A388" to "Airbus A380-800",
            "AT45" to "ATR 42",
            "AT76" to "ATR 72",
            "B463" to "BAe 146-300",
            "CRJ2" to "Bombardier CRJ200",
            "CRJ7" to "Bombardier CRJ700",
            "CRJ9" to "Bombardier CRJ900",
            "DH8C" to "Dash 8-300",
            "DH8D" to "Dash 8 Q400",
            "E170" to "Embraer E170",
            "E75L" to "Embraer E175",
            "E190" to "Embraer E190",
            "E195" to "Embraer E195",
            "E145" to "Embraer ERJ-145",
            "F100" to "Fokker 100",
            "F70" to "Fokker 70",
            "MD11" to "McDonnell Douglas MD-11",
            "SF34" to "Saab 340",
            "SB20" to "Saab 2000",
        )

    /** Types that look the same from outside: only the engines or a few details change. */
    private val twins =
        mapOf(
            "AT43" to "AT45",
            "AT46" to "AT45",
            "AT72" to "AT76",
            "AT73" to "AT76",
            "AT75" to "AT76",
            "B773" to "B77W",
            "E75S" to "E75L",
            "RJ1H" to "B463",
        )

    /** Other sizes or generations of the same aircraft, closest first. */
    private val relatives =
        mapOf(
            "BCS1" to "BCS3",
            "B733" to "B734",
            "B734" to "B733",
            "B735" to "B733",
            "B736" to "B738",
            "B737" to "B736 B738",
            "B738" to "B739",
            "B739" to "B738",
            "B37M" to "B738",
            "B38M" to "B738 B739",
            "B39M" to "B739 B738",
            "B3XM" to "B739 B738",
            "B741" to "B744",
            "B742" to "B744",
            "B743" to "B744",
            "B744" to "B748",
            "B748" to "B744",
            "B752" to "B753",
            "B753" to "B752",
            "B762" to "B763",
            "B764" to "B763",
            "B772" to "B77W",
            "B77L" to "B772",
            "B77W" to "B772",
            "B788" to "B789",
            "B789" to "B788",
            "B78X" to "B789 B788",
            "A30B" to "A306",
            "A318" to "A319 A320",
            "A319" to "A320",
            "A320" to "A319 A321",
            "A321" to "A320",
            "A19N" to "A319 A320",
            "A20N" to "A320 A319",
            "A21N" to "A321 A320",
            "A332" to "A333",
            "A333" to "A332",
            "A338" to "A332 A333",
            "A339" to "A333 A332",
            "A342" to "A343",
            "A345" to "A346 A343",
            "A346" to "A345 A343",
            "A35K" to "A359",
            "AT45" to "AT76",
            "AT76" to "AT45",
            "B461" to "B463",
            "B462" to "B463",
            "RJ70" to "B463",
            "RJ85" to "B463",
            "CRJ1" to "CRJ2",
            "CRJ7" to "CRJ9",
            "CRJ9" to "CRJ7",
            "CRJX" to "CRJ9 CRJ7",
            "DH8A" to "DH8C",
            "DH8B" to "DH8C",
            "E135" to "E145",
            "E45X" to "E145",
            "E170" to "E75L",
            "E75L" to "E170",
            "E190" to "E195",
            "E195" to "E190",
            "E290" to "E190 E195",
            "E295" to "E195 E190",
        )

    /** The name of a type, when Rasto knows it. */
    fun name(type: String?): String? = Cabin.of(type)?.name ?: names[type?.uppercase()]

    /** The model that looks like this type, when there is a picture of it. */
    fun exact(type: String?): String? =
        type?.uppercase()?.let { t -> twins[t] ?: t.takeIf(names::containsKey) }

    /** The models to look for a livery in: the exact one and then the closest. */
    fun models(type: String?): List<String> {
        val t = type?.uppercase() ?: return emptyList()
        val own = exact(t)
        return listOfNotNull(own) + relatives[own ?: t]?.split(' ').orEmpty()
    }
}
