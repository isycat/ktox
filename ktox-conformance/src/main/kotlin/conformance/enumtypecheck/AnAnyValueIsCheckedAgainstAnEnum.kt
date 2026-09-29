package conformance.enumtypecheck.ananyvalueischeckedagainstanenum

enum class Suit(val symbol: String) {
    HEARTS("h"),
    SPADES("s"),
}

enum class Plain { A, B }

class Box(val n: Int)

fun describe(value: Any?): String =
    when (value) {
        is Suit -> "suit " + value.symbol
        is Plain -> "plain " + value.name
        is Box -> "box " + value.n
        null -> "nothing"
        else -> "other"
    }

fun probe(): String {
    val values: List<Any?> = listOf(Suit.SPADES, Plain.B, Box(3), 7, null, Suit.HEARTS)
    val any: Any = Suit.SPADES
    val box: Any = Box(1)
    return values.joinToString(",") { describe(it) } +
        "|" + (any is Suit) + (any !is Suit) + (any is Plain) + (box is Suit) + (box !is Plain) +
        "|" + ((any as? Suit)?.symbol ?: "none") + ((box as? Suit)?.symbol ?: "none") + ((any as? Plain)?.name ?: "none")
}
