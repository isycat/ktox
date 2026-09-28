package conformance.stringplus.astringplusanyvaluejoinsthevaluesstring

fun probe(): String {
    val n = 3
    val c = 'x'
    val d: Int? = null
    var s = "s"
    s += 5
    s += 'y'
    val parts = listOf("v=" + n, "c=" + c, "a" + "b", "d=" + d, s, "t=" + true)
    return parts.joinToString("|")
}
