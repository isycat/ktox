package conformance.languageshapes7.asealedinterfacewithdataclassesandadataobjectanenummemberfun

sealed interface Event {
    val priority: Int
}

data class Click(val x: Int, val y: Int) : Event {
    override val priority: Int get() = 1
}

data class Key(val code: Char) : Event {
    override val priority: Int = 2
}

data object Tick : Event {
    override val priority: Int = 0
}

enum class Suit(val symbol: String) {
    HEARTS("h"),
    SPADES("s"),
    ;

    fun label(): String = name.lowercase() + symbol
}

fun describe(e: Event): String =
    when (e) {
        is Click -> "click" + e.x + e.y
        is Key -> "key" + e.code
        Tick -> "tick"
    }

fun probe(): String {
    val events: List<Event> = listOf(Click(1, 2), Tick, Key('k'), Tick)
    val described = events.joinToString(",") { describe(it) }
    val prios = events.map { it.priority }
    val ticks = events.count { it == Tick }
    val labels = Suit.entries.joinToString(",") { it.label() }
    val spades = Suit.valueOf("SPADES")
    return described + "|" + prios + ticks + "|" + labels + "|" + spades.label() + "|" + (Tick.toString()) + "|" + (Click(1, 2) == Click(1, 2)) + (events[1] === Tick)
}
