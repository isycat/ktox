package conformance.numericliteral.aliteraltheexpectedtypemakesalongisalong

fun probe(): String {
    val big = 3000000000L
    return "" + maxOf(5, big) + "," + minOf(big, 7)
}
