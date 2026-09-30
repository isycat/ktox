package conformance.localtyping.alocaliswhatitsinitializeranswers

class Registry {
    private val held = mutableMapOf(2 to "b", 1 to "a")

    fun byId(): MutableMap<Int, String> = held

    fun ids(): Set<Int> = held.keys.toSet()
}

fun other(): MutableMap<Int, String> = mutableMapOf(2 to "b", 1 to "a")

fun names(): List<String> = listOf("b", "a")

fun tags(): MutableSet<String> = mutableSetOf("x", "y")

fun maybe(flag: Boolean): Map<Int, String>? = if (flag) mapOf(1 to "one") else null

fun p1(): String {
    val m = other()
    return "" + m.size + m[3] + m[1] + (2 in m) + m.keys + m.values + m.entries.size + m.isEmpty()
}

fun p2(): String {
    val m = other()
    val n = m.size
    return "" + n + m.size.toString() + "${m.size}" + m[3].toString()
}

fun p3(): String {
    val m = other() ?: mutableMapOf()
    val fallback = maybe(false) ?: mapOf(9 to "nine")
    val some = maybe(true) ?: mapOf()
    return "" + m.size + m[2] + fallback.size + fallback[9] + some.size + some[1]
}

fun p4(): String {
    val xs = names()
    val s = tags()
    s.add("x")
    s.add("z")
    return "" + xs.size + xs[0] + s.size + ("z" in s) + s
}

fun p5(): String {
    val r = Registry()
    val m = r.byId()
    val ids = r.ids()
    m[3] = "c"
    return "" + m.size + m[3] + ids.size + (2 in ids) + ids
}

fun probe(): String = p1() + "|" + p2() + "|" + p3() + "|" + p4() + "|" + p5()
