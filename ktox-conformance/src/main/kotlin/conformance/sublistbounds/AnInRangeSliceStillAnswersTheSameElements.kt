package conformance.sublistbounds.aninrangeslicestillanswersthesameelements

fun probe(): String {
    val xs = listOf(1, 2, 3, 4)
    return xs.subList(1, 3).joinToString(",") + "|" + xs.subList(1, 3).size
}
