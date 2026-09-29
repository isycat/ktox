package conformance.languageshapes7.anenumoverridinganinterfacesmemberanswersthroughtheinterface

interface Labelled {
    fun label(): String
}

enum class Suit(val symbol: String) : Labelled {
    HEARTS("h"),
    SPADES("s"),
    ;

    override fun label(): String = name.lowercase() + symbol
}

fun probe(): String {
    val labelled: Labelled = Suit.SPADES
    return labelled.label()
}
