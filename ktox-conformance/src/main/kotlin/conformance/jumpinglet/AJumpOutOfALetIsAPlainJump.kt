package conformance.jumpinglet.ajumpoutofaletisaplainjump

class Lookups {
    private val known = mutableMapOf<Int, String>()
    var misses = 0

    fun lookUp(
        key: Int,
        find: () -> String,
    ): String {
        known[key]?.let { return it }
        misses += 1
        val found = find()
        known[key] = found
        return found
    }

    fun firstLong(words: List<String>): String? {
        for (w in words) {
            w.takeIf { it.length > 3 }?.let { return it.uppercase() }
        }
        return null
    }

    fun labelled(
        key: Int,
        prefix: String,
    ): String {
        known[key]?.let { held -> return prefix + held }
        return prefix + "?"
    }

    fun nested(keys: List<Int>): String {
        keys.forEach { k ->
            known[k]?.let { return "first:" + it }
        }
        return "none"
    }

    fun alsoJumps(key: Int): Int {
        known[key]?.also { return it.length }
        return -1
    }

    fun sideEffectReceiver(): String {
        (misses.also { misses += 10 }.takeIf { it > 100 })?.let { return "big" + it }
        return "small" + misses
    }
}

fun probe(): String {
    val l = Lookups()
    val a = l.lookUp(1) { "one" }
    val b = l.lookUp(1) { "uno" }
    val c = l.lookUp(2) { "two" }
    return "" + a + b + c + l.misses + l.firstLong(listOf("a", "bb", "cccc", "ddddd")) + l.firstLong(listOf("a")) +
        l.labelled(1, ">") + l.labelled(9, ">") + l.nested(listOf(7, 2, 1)) + l.nested(listOf(8)) +
        l.alsoJumps(2) + l.alsoJumps(5) + l.sideEffectReceiver() + l.misses
}
