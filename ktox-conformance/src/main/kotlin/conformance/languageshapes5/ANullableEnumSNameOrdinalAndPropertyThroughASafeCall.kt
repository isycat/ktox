package conformance.languageshapes5.anullableenumsnameordinalandpropertythroughasafecall

enum class Suit(val symbol: String) {
    HEARTS("h"),
    SPADES("s"),
}

fun pick(n: Int): Suit? = if (n == 0) null else Suit.entries[n - 1]

fun probe(): String {
    val a = pick(1)
    val b = pick(0)
    return "" + a?.name + "," + a?.ordinal + "," + a?.symbol + "|" + b?.name + "," + b?.symbol + "|" + (a?.name ?: "-") + (b?.symbol ?: "-")
}
