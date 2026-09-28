package conformance.elementequality.mutablesetaddanswerskotlinsbooleanandneverdoubleinserts

data class P(val a: Int)

fun probe(): String {
    val s = mutableSetOf<P>()
    val first = s.add(P(1))
    val second = s.add(P(1))
    val bulk = s.addAll(listOf(P(1), P(2)))
    return "$first/$second/$bulk/${s.size}"
}
