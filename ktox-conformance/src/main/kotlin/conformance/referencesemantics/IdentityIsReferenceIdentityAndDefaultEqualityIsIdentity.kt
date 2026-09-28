package conformance.referencesemantics.identityisreferenceidentityanddefaultequalityisidentity

class Tag(val n: Int)
fun probe(): String {
    val a = Tag(1)
    val b = a
    val c = Tag(1)
    return "${a === b},${a === c},${a == c},${a == b}"
}
