package conformance.collectioninterfaces.amapisloopedbyitsentries

private val m = mapOf("a" to 1, "b" to 2)

fun <K, V> Map<out K, V>.joined(): String {
    var text = ""
    for (element in this) text += element.key.toString() + "=" + element.value
    return text
}

fun looped(): String {
    var text = ""
    for (e in m) text += e.key + e.value
    for (e in m.entries) text += e.key + e.value
    for ((k, v) in m) text += k + v
    for (e in m + ("c" to 3)) text += e.key
    for (e in mutableMapOf(1 to "x")) text += "" + e.key + e.value
    return text
}

fun kept(): String {
    val made = mutableMapOf<String, Int>().also { it["a"] = 1 }
    val sized = m.let { it.size + it.getValue("b") }
    val taken = m.takeIf { it.containsKey("a") }
    return "" + made + sized + taken + m.toMutableMap().also { it["c"] = 3 }
}

fun probe(): String = looped() + m.joined() + emptyMap<Int, Int>().joined() + kept()
