package conformance.languageshapes.indicesandlastindexdescribealist

fun probe(): String {
    val xs = listOf("p", "q", "r")
    var out = ""
    for (i in xs.indices) out += i
    return out + "|" + xs.lastIndex + "|" + (2 in xs.indices) + "|" + (3 in xs.indices)
}
