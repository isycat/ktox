package conformance.languageshapes3.anobjectwithstateandacompanionfactorywithaconst

object Registry {
    private val items = mutableListOf<String>()
    var created = 0

    init {
        items.add("seed")
    }

    fun add(s: String): Int {
        items.add(s)
        created++
        return items.size
    }

    fun dump(): String = items.joinToString("+")
}

class Ticket private constructor(val id: Int) {
    companion object {
        const val PREFIX = "T-"
        private var next = 1

        fun issue(): Ticket = Ticket(next++)
    }

    fun label(): String = PREFIX + id
}

fun probe(): String {
    Registry.add("a")
    val n = Registry.add("b")
    val t1 = Ticket.issue()
    val t2 = Ticket.issue()
    return Registry.dump() + n + Registry.created + "|" + t1.label() + t2.label() + Ticket.PREFIX
}
