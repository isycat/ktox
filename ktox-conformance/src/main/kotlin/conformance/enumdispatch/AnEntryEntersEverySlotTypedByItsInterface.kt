package conformance.enumdispatch.anentryenterseveryslottypedbyitsinterface

// An enum's entry stands wherever an interface the enum implements is expected: a `when` branch, an elvis, a
// variable's assignment, a lambda's result, a slot typed by a SUPER-interface, a nullable entry into a nullable slot, a
// list's element handed to `indexOf`, an `Any` asked whether it is the interface, and a `when` asking whether an
// interface-typed value is the enum. Through every slot the entry answers the interface's members, its defaults, its
// own string form and its own equality.
interface Named {
    val title: String
}

interface Labelled : Named {
    fun label(): String

    fun shout(): String = label().uppercase() + "!"
}

enum class Suit(override val title: String) : Labelled {
    HEARTS("h"),
    SPADES("s"),
    ;

    override fun label(): String = name.lowercase() + title
}

class Card(val rank: Int) : Labelled {
    override val title: String get() = "c" + rank

    override fun label(): String = "card" + rank
}

fun pick(flag: Boolean): Labelled =
    when {
        flag -> Suit.SPADES
        else -> Card(2)
    }

fun orDefault(card: Card?): Labelled = card ?: Suit.HEARTS

fun named(n: Named?): String = n?.title ?: "-"

fun kindOf(labelled: Labelled): String =
    when (labelled) {
        is Suit -> "suit:" + labelled.name
        else -> "other"
    }

fun probe(): String {
    var slot: Labelled = Card(3)
    slot = Suit.HEARTS
    val make: () -> Labelled = { Suit.SPADES }
    val viaSuper: Named = Suit.SPADES
    val maybe: Suit? = if (slot.label().length > 2) null else Suit.HEARTS
    val absent: Suit? = null
    val held: Any = Suit.HEARTS
    val suits: List<Labelled> = listOf(Suit.HEARTS, Suit.SPADES)
    return pick(true).label() + "," + pick(false).label() + "|" + orDefault(null).shout() + "," + orDefault(Card(4)).shout() + "|" +
        slot.label() + "|" + make().label() + "|" + viaSuper.title + "|" + named(maybe) + named(absent) + "|" + (held is Labelled) +
        (held is Card) + "|" + suits.indexOf(Suit.SPADES) + (Suit.HEARTS in suits) + "|" + suits.size + "|" + kindOf(pick(true)) + "," +
        kindOf(pick(false)) + "|" + (slot == Suit.HEARTS) + (suits[1] == slot)
}
