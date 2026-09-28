package conformance.bytetostring.abyteprintsitsnumberaloneandinalist

fun probe(): String {
    val small: Byte = 65
    val negative: Byte = -3
    return "" + small + "," + negative + "," + listOf(small, negative)
}
