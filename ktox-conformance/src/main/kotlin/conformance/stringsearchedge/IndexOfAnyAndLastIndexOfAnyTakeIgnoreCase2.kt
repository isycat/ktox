package conformance.stringsearchedge.indexofanyandlastindexofanytakeignorecase2

fun probe(): String {
    val abcab = "abcab"
    val abc = "abc"
    val empty = ""
    return listOf(
        abcab.lastIndexOfAny(listOf("a"), 2),
        abcab.lastIndexOfAny(charArrayOf('a', 'b'), 2),
        abc.lastIndexOfAny(listOf("")),
        abc.lastIndexOfAny(listOf("", "c"), 10),
        abc.indexOfAny(listOf("", "z"), 10),
        abc.indexOfAny(listOf(""), 10),
        abc.indexOfAny(listOf("c", "b")),
        abc.lastIndexOfAny(listOf("a", "b")),
        empty.lastIndexOfAny(listOf("")),
        empty.indexOfAny(listOf("")),
        abc.indexOfAny(listOf("b"), -5),
    ).joinToString("|")
}
