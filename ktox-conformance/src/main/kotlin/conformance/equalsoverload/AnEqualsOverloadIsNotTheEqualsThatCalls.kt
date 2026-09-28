package conformance.equalsoverload.anequalsoverloadisnottheequalsthatcalls

class Word(val s: String) {
    fun equals(other: Word): Boolean = other.s == s
}

class Tag(val s: String) {
    override fun equals(other: Any?): Boolean = other is Tag && other.s == s
}

fun probe(): String {
    val a = Word("hi")
    val b = Word("hi")
    val words = listOf(a)
    val tags = listOf(Tag("x"))
    return "" + (a == b) + "," + (a != b) + "," + a.equals(b) + "," + words.contains(b) +
        "|" + (Tag("x") == Tag("x")) + "," + tags.contains(Tag("x"))
}
