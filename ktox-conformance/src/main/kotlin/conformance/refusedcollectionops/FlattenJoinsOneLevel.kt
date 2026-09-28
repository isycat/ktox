package conformance.refusedcollectionops.flattenjoinsonelevel

fun probe(): String {
    val xss = listOf(listOf(1, 2), listOf(3))
    return "${xss.flatten().size}|${xss.flatten().joinToString()}"
}
