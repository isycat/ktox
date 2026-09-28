package conformance.nullelement.alambdaseesthenullthecollectionholds

fun probe(): String {
    val xs = listOf("a", null, "bb")
    return "${xs.filterNotNull().joinToString()}|${xs.filterNotNull().size}"
}
