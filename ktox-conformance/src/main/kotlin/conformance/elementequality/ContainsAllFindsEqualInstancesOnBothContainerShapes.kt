package conformance.elementequality.containsallfindsequalinstancesonbothcontainershapes

data class P(val a: Int)

fun probe(): String {
    val list = listOf(P(1), P(2)).containsAll(listOf(P(1)))
    val set = setOf(P(1), P(2)).containsAll(listOf(P(2), P(9)))
    return "$list/$set"
}
