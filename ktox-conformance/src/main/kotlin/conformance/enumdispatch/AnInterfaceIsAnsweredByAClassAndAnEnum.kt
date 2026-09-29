package conformance.enumdispatch.aninterfaceisansweredbyaclassandanenum

interface Labelled {
    fun label(): String

    fun scaled(by: Int): Int
}

enum class Suit(val symbol: String) : Labelled {
    HEARTS("h"),
    SPADES("s"),
    ;

    override fun label(): String = name.lowercase() + symbol

    override fun scaled(by: Int): Int = (ordinal + 1) * by
}

class Card(val rank: Int) : Labelled {
    override fun label(): String = "card" + rank

    override fun scaled(by: Int): Int = rank * by
}

fun show(labelled: Labelled): String = labelled.label() + ":" + labelled.scaled(10)

fun probe(): String {
    val all: List<Labelled> = listOf(Suit.SPADES, Card(4), Suit.HEARTS)
    val maybe: Labelled? = if (all.size > 2) Suit.HEARTS else null
    return all.joinToString(",") { show(it) } + "|" + all.map { it.label() } + "|" + maybe?.label() + "|" + Suit.SPADES.label()
}
