package conformance.enumbody.aboundreferencetoacomputedentryholdstheentry

enum class Suit(val symbol: String) {
    HEARTS("h"),
    SPADES("s"),
    ;

    fun times(n: Int): String = symbol.repeat(n)
}

var picks = 0

fun pick(): Suit {
    picks++
    return if (picks == 1) Suit.SPADES else Suit.HEARTS
}

fun probe(): String {
    val times = pick()::times
    val symbol = pick()::symbol
    val before = picks
    return "" + before + times(2) + times(3) + symbol() + picks
}
