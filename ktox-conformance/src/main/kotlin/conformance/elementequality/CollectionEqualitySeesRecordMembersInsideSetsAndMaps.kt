package conformance.elementequality.collectionequalityseesrecordmembersinsidesetsandmaps

data class P(val a: Int)

fun probe(): String {
    val sets = setOf(P(1)) == setOf(P(1))
    val maps = mapOf(P(1) to "x") == mapOf(P(1) to "x")
    val differs = setOf(P(1)) == setOf(P(2))
    return "$sets/$maps/$differs"
}
