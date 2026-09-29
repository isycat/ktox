package conformance.enumgeneric.areifiedenumislistedandnamed

enum class Suit(val symbol: String) {
    HEARTS("h"),
    SPADES("s"),
}

enum class Plain { A, B }

inline fun <reified T : Enum<T>> names(): String = enumValues<T>().joinToString("/") { it.name }

inline fun <reified T : Enum<T>> named(name: String): T = enumValueOf<T>(name)

fun probe(): String =
    names<Suit>() + names<Plain>() + "|" + named<Suit>("SPADES").symbol + named<Plain>("B") + "|" +
        enumValues<Suit>().size + enumValueOf<Plain>("A")
