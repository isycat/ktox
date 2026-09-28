package conformance.dataclassreference.areferencefieldinsideadataclasscomparesitsownkotlinequality

data class Inner(val n: Int)
data class Outer(val inner: Inner, val tag: String)
fun probe(): String {
    val a = Outer(Inner(1), "t")
    val b = Outer(Inner(1), "t")
    val c = Outer(Inner(2), "t")
    return "${a == b},${a == c}"
}
