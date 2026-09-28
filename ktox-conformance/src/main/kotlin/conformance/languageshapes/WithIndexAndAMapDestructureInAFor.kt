package conformance.languageshapes.withindexandamapdestructureinafor

fun probe(): String {
    var out = ""
    for ((i, v) in listOf("a", "b", "c").withIndex()) out += "" + i + v
    for ((k, v) in mapOf("x" to 1, "y" to 2)) out += k + v
    val last = listOf("p", "q").withIndex().last()
    return out + "|" + last.index + last.value
}
