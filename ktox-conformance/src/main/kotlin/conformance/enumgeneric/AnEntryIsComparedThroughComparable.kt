package conformance.enumgeneric.anentryiscomparedthroughcomparable

enum class Suit(val symbol: String) {
    HEARTS("z"),
    SPADES("a"),
}

fun <T : Comparable<T>> larger(a: T, b: T): T = if (a > b) a else b

fun probe(): String = "" + larger(Suit.HEARTS, Suit.SPADES).name + larger(3, 7) + larger("b", "a")
