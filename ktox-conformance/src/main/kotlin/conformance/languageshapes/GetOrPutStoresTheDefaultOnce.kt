package conformance.languageshapes.getorputstoresthedefaultonce

fun probe(): String {
    val counts = mutableMapOf<String, Int>()
    for (w in listOf("a", "b", "a")) counts[w] = counts.getOrPut(w) { 0 } + 1
    return "" + counts["a"] + "|" + counts["b"] + "|" + counts.getOrPut("c") { 9 }
}
