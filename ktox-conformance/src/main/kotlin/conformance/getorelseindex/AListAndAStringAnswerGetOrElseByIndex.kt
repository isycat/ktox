package conformance.getorelseindex.alistandastringanswergetorelsebyindex

// A list's and a String's getOrElse: the element at the index, else what the default answers for that index - which
// it may read, or not.
fun probe(): String {
    val xs = listOf(10, 20)
    val word = "abc"
    return listOf(
        xs.getOrElse(1) { -1 }.toString(),
        xs.getOrElse(5) { it * 100 }.toString(),
        xs.getOrElse(-1) { 7 }.toString(),
        word.getOrElse(0) { 'z' }.toString(),
        word.getOrElse(9) { 'z' }.toString(),
        word.getOrElse(4) { i -> 'a' + i }.toString(),
    ).joinToString("\n")
}
