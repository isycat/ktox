package conformance.enummemberfunction.abooleanmemberthroughasafecallanswersfalsenotnull

enum class RoundParity {
    EVEN,
    ODD,
    ;

    fun holds(round: Int): Boolean = (round % 2 == 0) == (this == EVEN)
}

class Offer(val name: String, val rounds: RoundParity?)

fun pickParity(b: Boolean): RoundParity? = if (b) RoundParity.EVEN else null

fun probe(): String {
    val p = pickParity(true)
    val none = pickParity(false)
    val offers = listOf(Offer("a", RoundParity.EVEN), Offer("b", RoundParity.ODD), Offer("c", null))
    val dealt = offers.filter { it.rounds?.holds(3) != false }.map { it.name }
    return "" + p?.holds(3) + "," + p?.holds(4) + "," + none?.holds(3) + "," + (p?.holds(3) == false) + "," + dealt
}
