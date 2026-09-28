package conformance.enummemberfunction.amemberfunctionreadingthisiscalledonanentry

enum class RoundParity {
    EVEN,
    ODD,
    ;

    fun holds(round: Int): Boolean = (round % 2 == 0) == (this == EVEN)
}

fun probe(): String =
    "" + RoundParity.EVEN.holds(3) + "," + RoundParity.ODD.holds(3) + "," + RoundParity.EVEN.holds(4)
