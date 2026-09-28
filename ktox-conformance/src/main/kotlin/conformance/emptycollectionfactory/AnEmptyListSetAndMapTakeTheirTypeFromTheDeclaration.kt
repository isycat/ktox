package conformance.emptycollectionfactory.anemptylistsetandmaptaketheirtypefromthedeclaration

fun probe(): String {
    val xs: MutableList<Int> = mutableListOf()
    xs.add(1)
    val ys: List<String> = listOf()
    val zs: List<Int> = emptyList()
    val s: MutableSet<Int> = mutableSetOf()
    s.add(2)
    val m: MutableMap<String, Int> = mutableMapOf()
    m["a"] = 3
    return "" + xs.size + "|" + ys.size + "|" + zs.size + "|" + s.size + "|" + m.size
}
