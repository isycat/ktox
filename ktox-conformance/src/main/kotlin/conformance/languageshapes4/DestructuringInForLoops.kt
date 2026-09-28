package conformance.languageshapes4.destructuringinforloops

fun probe(): String {
    val sb = StringBuilder()
    for ((i, v) in listOf("a", "b").withIndex()) sb.append(i).append(v)
    for ((k, v) in mapOf("x" to 1, "y" to 2)) sb.append(k).append(v)
    for ((a, b) in listOf(1 to "p", 2 to "q")) sb.append(a).append(b)
    for (i in listOf(4, 5).indices) sb.append(i)
    return sb.toString()
}
