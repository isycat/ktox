package conformance.stringsearchedge.indexofanyandlastindexofanytakeignorecase

fun probe(): String {
    val abcb = "abcb"
    val abc = "abc"
    val empty = ""
    val mixed = "aXbX"
    val twice = "abcabc"
    return listOf(
        abcb.lastIndexOf("b", 2),
        abcb.lastIndexOf('b', 2),
        abc.lastIndexOf(""),
        empty.lastIndexOf(""),
        abc.lastIndexOf("", 10),
        abc.lastIndexOf("", 10, ignoreCase = true),
        abc.lastIndexOf("a", -1),
        abc.lastIndexOf('a', -1),
        mixed.lastIndexOf("x", 2, ignoreCase = true),
        mixed.lastIndexOf('x', ignoreCase = true),
        twice.lastIndexOf("bc", 3),
        twice.lastIndexOf("bc", 4),
        abc.lastIndexOf("abcd"),
        abc.indexOf("a", -2),
        abc.indexOf('a', -2),
        abc.indexOf("", 10),
        abc.indexOf("", 10, ignoreCase = true),
        abc.indexOf("", 3, ignoreCase = true),
        mixed.indexOf("x", 2, ignoreCase = true),
        abc.indexOf('c', 5),
        empty.indexOf(""),
    ).joinToString("|")
}
