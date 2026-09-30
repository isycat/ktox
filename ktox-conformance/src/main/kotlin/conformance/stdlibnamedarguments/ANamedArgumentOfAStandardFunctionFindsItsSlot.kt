package conformance.stdlibnamedarguments.anamedargumentofastandardfunctionfindsitsslot

fun step(log: MutableList<String>, tag: String, value: Int): Int {
    log.add(tag)
    return value
}

fun probe(): String {
    val xs = listOf(3, 1, 2)
    val a = xs.joinToString(prefix = "<", separator = "-")
    val b = xs.joinToString(postfix = ">")
    val c = xs.joinToString(separator = "+") { "" + it * 2 }
    val ints = intArrayOf(1, 2, 3)
    ints.fill(fromIndex = 1, element = 4)
    val d = xs.take(n = 2)
    val e = xs.subList(toIndex = 3, fromIndex = 1)
    val f = "ab".padStart(length = 5, padChar = '.')
    val g = xs.windowed(step = 1, size = 2)
    val h = mapOf(1 to "a").getOrElse(key = 2) { "z" }
    val i = maxOf(b = 3, a = 9)
    val j = xs.fold(initial = 10) { acc, x -> acc + x }
    val log = mutableListOf<String>()
    val k = intArrayOf(0, 0, 0, 0)
    k.fill(toIndex = step(log, "to", 3), fromIndex = step(log, "from", 1), element = step(log, "element", 7))
    val l = "a-b".replace(ignoreCase = true, newValue = "+", oldValue = "-")
    return "" + a + b + c + ints.toList() + d + e + f + g + h + i + j + k.toList() + log + l
}
