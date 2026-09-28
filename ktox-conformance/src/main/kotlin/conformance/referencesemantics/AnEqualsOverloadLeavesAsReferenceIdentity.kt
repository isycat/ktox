package conformance.referencesemantics.anequalsoverloadleavesasreferenceidentity

class Word(val s: String) {
    fun equals(other: Word): Boolean = other.s == s
}
fun probe(): String {
    val a = Word("hi")
    val b = Word("hi")
    val c = Word("no")
    return "${a == b},${a == c},${a === b},${a.equals(b)}"
}
