package conformance.doubletostring.adoubleinsideacollectionkeepsitsfraction

fun probe(): String {
    val values = listOf(1.0, 2.5, 3.0)
    val byName = mapOf("a" to 1.0)
    val pair = 1.0 to 2.0
    return "" + values + "," + byName + "," + pair + "," + values.joinToString("|")
}
