package conformance.elementequality.builderscollapsestructuralkeys

data class P(val a: Int)

fun probe(): String {
    val grouped = listOf(P(1), P(1), P(2)).groupBy { it }
    val associated = listOf("a", "b").associateBy { P(it.length) }
    val paired = listOf(P(1) to "x", P(1) to "y").toMap()
    return "${grouped.size}/${grouped[P(1)]?.size}/${associated.size}/" +
        "${paired.size}/${paired[P(1)]}"
}
