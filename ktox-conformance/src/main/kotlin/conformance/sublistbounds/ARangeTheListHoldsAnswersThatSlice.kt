package conformance.sublistbounds.arangethelistholdsanswersthatslice

fun probe(): String {
    val xs = listOf(1, 2, 3, 4)
    val sub = xs.subList(1, 3)
    var out = ""
    for (x in sub) out = out + x + ","
    return "" + out + "|" + sub.size
}
