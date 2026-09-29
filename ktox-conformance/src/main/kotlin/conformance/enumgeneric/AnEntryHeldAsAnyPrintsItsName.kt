package conformance.enumgeneric.anentryheldasanyprintsitsname

enum class Suit(val symbol: String) {
    HEARTS("h"),
    SPADES("s"),
}

fun show(value: Any): String = "<" + value + ">"

fun probe(): String {
    val held: List<Any> = listOf(Suit.SPADES, 1, "x")
    return show(Suit.HEARTS) + held
}
