package conformance.languageshapes3.mutationgetorputsortedbydescendingpredicatesflattenanddistin

fun probe(): String {
    val xs = listOf(5, 3, 8, 1, 9, 2)
    val mutable = xs.toMutableList()
    mutable.removeAt(0)
    mutable.add(0, 7)
    mutable[1] = 4
    val m = mutableMapOf("a" to 1)
    m["b"] = 2
    m.getOrPut("c") { 3 }
    m.getOrPut("a") { 9 }
    m.remove("b")
    val sorted = xs.sortedByDescending { it }.take(3).joinToString("")
    val stats = "" + xs.any { it > 8 } + xs.all { it > 0 } + xs.none { it == 4 } + xs.count { it < 4 } + xs.indexOfFirst { it > 6 } + xs.last { it < 5 } + (xs.firstOrNull { it > 100 } ?: -1)
    val flat = listOf(listOf(1, 2), listOf(3)).flatten().joinToString("") + listOf(1, 2, 3).flatMap { listOf(it, it * 10) }.joinToString(",")
    val distinct = listOf(1, 1, 2, 3, 3).distinct().joinToString("") + listOf("b", "a", "b").toSet().size
    return mutable.joinToString("") + "|" + m + "|" + sorted + "|" + stats + "|" + flat + "|" + distinct
}
