package conformance.booleanlist.abooleanlistloopswritesandsortsoverrealvalues

fun probe(): String {
    val flags = mutableListOf(true, false, true)
    var n = 0
    for (f in flags) if (f) n++
    flags[1] = !flags[1]
    val sorted = listOf(true, false, true).sorted()
    return "" + n + "," + flags[1] + "," + sorted[0] + "," + sorted[2]
}
