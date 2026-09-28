package conformance.languageshapes5.mutablelistmapandsetoperationsinplace

fun probe(): String {
    val xs = mutableListOf(5, 3, 8, 1)
    xs.add(7)
    xs.remove(3)
    xs.removeAt(0)
    xs[0] = 9
    xs.addAll(listOf(2, 2))
    val a = xs.joinToString(",")
    xs.sort()
    val b = xs.joinToString(",")
    xs.sortDescending()
    val c = xs.joinToString(",")
    xs.reverse()
    xs.removeAll { it == 2 }
    val d = xs.joinToString(",") + ":" + xs.indexOf(9) + ":" + xs.lastIndexOf(7)
    val ws = mutableListOf("pear", "fig", "apple")
    ws.sortBy { it.length }
    val e = ws.joinToString(",")
    ws.retainAll { it.length > 3 }
    val f = ws.joinToString(",")
    val m = mutableMapOf("a" to 1)
    m.getOrPut("b") { 2 }
    m.getOrPut("a") { 99 }
    m.putIfAbsent("c", 3)
    m.remove("a")
    m["d"] = m.getOrDefault("zz", 10) + 1
    val g = m.entries.joinToString(",") { it.key + "=" + it.value }
    val set = mutableSetOf(1, 2, 3)
    set.add(2)
    set.remove(1)
    set.addAll(listOf(3, 4))
    val h = set.joinToString(",") + ":" + set.size + ":" + set.contains(4)
    val keep = mutableSetOf(1, 2, 3, 4)
    keep.retainAll(setOf(2, 4, 6))
    val i = keep.joinToString(",")
    return a + "|" + b + "|" + c + "|" + d + "|" + e + "|" + f + "|" + g + "|" + h + "|" + i
}
