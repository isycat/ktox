package conformance.enumgeneric.anenumisreadthroughitssupertype

enum class Suit(val symbol: String) {
    HEARTS("h"),
    SPADES("s"),
}

enum class Plain { A, B }

fun <T : Enum<T>> show(entry: T): String = entry.name + entry.ordinal

fun describe(entry: Enum<*>): String = entry.name + ":" + entry.ordinal + ":" + entry

fun <T : Comparable<T>> larger(a: T, b: T): T = if (a > b) a else b

fun probe(): String =
    show(Suit.SPADES) + show(Plain.A) + "|" + describe(Suit.HEARTS) + describe(Plain.B) + "|" + larger(Suit.HEARTS, Suit.SPADES) +
        larger(Plain.B, Plain.A) + "|" + Suit.SPADES.compareTo(Suit.HEARTS) + (Plain.A < Plain.B) +
        listOf(Suit.SPADES, Suit.HEARTS).sorted() + listOf(Plain.B, Plain.A).max()
