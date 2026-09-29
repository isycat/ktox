package conformance.stringplus.atextisjoinedbynamewhereitmaybenull

fun probe(): String {
    val maybe: String? = if ("x".length == 1) "a" else null
    val none: String? = if ("x".length == 2) "b" else null
    val join = String::plus
    return "" + maybe?.plus(1) + "|" + none?.plus(2) + "|" + join("b", 3) + "|" + listOf("c", "d").map { it.plus(true) }
}
