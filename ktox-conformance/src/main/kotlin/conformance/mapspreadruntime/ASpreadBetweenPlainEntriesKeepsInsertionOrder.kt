package conformance.mapspreadruntime.aspreadbetweenplainentrieskeepsinsertionorder

fun probe(): String {
    val ps = arrayOf("a" to 1, "b" to 2)
    return mapOf("z" to 0, *ps, "c" to 3).keys.joinToString(",")
}
