package conformance.enumbody.aboundreferencetoamemberiscalled

enum class Suit(val symbol: String) {
    HEARTS("h"),
    SPADES("s"),
    ;

    fun twice(): String = symbol + symbol

    fun times(n: Int): String = symbol.repeat(n)
}

fun probe(): String {
    val bound = Suit.SPADES::twice
    val unbound = Suit::twice
    val times = Suit.HEARTS::times
    return bound() + unbound(Suit.HEARTS) + times(3) + Suit.entries.map(Suit::twice) + Suit.entries.map(Suit::symbol) +
        Suit.entries.map(Suit::name)
}
