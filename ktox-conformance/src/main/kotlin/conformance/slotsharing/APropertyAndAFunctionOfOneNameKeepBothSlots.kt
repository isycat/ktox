package conformance.slotsharing.apropertyandafunctionofonenamekeepbothslots

object PassiveLookups {
    private val inEffect: MutableMap<Int, String> = mutableMapOf()

    var asked = 0

    internal fun inEffect(
        key: Int,
        find: () -> String,
    ): String {
        asked += 1
        inEffect[key]?.let { return it }
        val found = find()
        inEffect[key] = found
        return found
    }

    fun forget() {
        inEffect.clear()
    }

    val held: Int
        get() = inEffect.size
}

class Counter(val count: Int) {
    fun count(extra: Int): Int = count + extra

    val label = "c"

    fun label(prefix: String): String = prefix + label + count
}

class Box {
    val items = mutableListOf(1, 2)

    fun items(): List<Int> = items.map { it * 10 }

    companion object {
        val made = 3

        fun made(more: Int): Int = made + more
    }
}

fun reading(counter: Counter): String = "" + counter.count + counter.count(1) + counter.label(">")

fun probe(): String {
    val first = PassiveLookups.inEffect(1) { "one" }
    val again = PassiveLookups.inEffect(1) { "uno" }
    val second = PassiveLookups.inEffect(2) { "two" }
    val held = PassiveLookups.held
    PassiveLookups.forget()
    val after = PassiveLookups.held
    val counter = Counter(4)
    val box = Box()
    val viaReference: (Int) -> Int = Box.Companion::made
    return "" + first + again + second + held + after + PassiveLookups.asked + reading(counter) + box.items + box.items() +
        Box.made + Box.made(2) + viaReference(5)
}
