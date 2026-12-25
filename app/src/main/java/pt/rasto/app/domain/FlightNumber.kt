package pt.rasto.app.domain

data class FlightNumber(val airline: String, val number: String) {
    override fun toString() = "$airline $number"

    val compact
        get() = airline + number

    companion object {
        private val ICAO = Regex("^([A-Z]{3})0*(\\d{1,4}[A-Z]?)$")
        private val IATA = Regex("^([A-Z][A-Z0-9]|[0-9][A-Z])0*(\\d{1,4}[A-Z]?)$")

        /** Accepts "BA 430", "ba430", "BAW430" or "U2 7654". */
        fun parse(text: String): FlightNumber? {
            val s = text.uppercase().filter { it.isLetterOrDigit() }
            val m = ICAO.find(s) ?: IATA.find(s) ?: return null
            return FlightNumber(m.groupValues[1], m.groupValues[2])
        }
    }
}
