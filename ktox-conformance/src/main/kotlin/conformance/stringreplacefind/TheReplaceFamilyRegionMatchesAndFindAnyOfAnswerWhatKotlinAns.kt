package conformance.stringreplacefind.thereplacefamilyregionmatchesandfindanyofanswerwhatkotlinans

fun show(p: Pair<Int, String>?): String = if (p == null) "null" else "" + p.first + ":" + p.second

fun probe(): String {
    val s = "key=value=more"
    val t = "one two three"
    val u = "one two one"
    val empty = ""
    return listOf(
        s.replaceAfter("=", "X"),
        s.replaceAfterLast("=", "X"),
        s.replaceBefore("=", "K"),
        s.replaceBeforeLast("=", "K"),
        s.replaceAfter("#", "X"),
        s.replaceAfter("#", "X", "none"),
        s.replaceBefore('=', "K"),
        s.replaceAfter(replacement = "R", delimiter = "value"),
        s.replaceBeforeLast("", "E"),
        s.replaceAfterLast("", "E"),
        empty.replaceAfterLast("", "E"),
        "abc".regionMatches(1, "xbcx", 1, 2).toString(),
        "abc".regionMatches(0, "ABC", 0, 3).toString(),
        "abc".regionMatches(thisOffset = 0, other = "ABC", otherOffset = 0, length = 3, ignoreCase = true).toString(),
        "abc".regionMatches(2, "xbc", 1, 2).toString(),
        show(t.findAnyOf(listOf("two", "one"))),
        show(t.findAnyOf(listOf("x", "three"), 2)),
        show(t.findAnyOf(listOf("TWO"), ignoreCase = true)),
        show(t.findAnyOf(listOf("zz"))),
        show(u.findLastAnyOf(listOf("one", "two"))),
        show(u.findLastAnyOf(listOf("two"), 6)),
        show(u.findLastAnyOf(listOf("ONE"), ignoreCase = true)),
        show("abc".findLastAnyOf(listOf(""), 10)),
        show("abc".findLastAnyOf(listOf(""))),
        show(empty.findLastAnyOf(listOf(""))),
        show("abc".findAnyOf(listOf(""), 10)),
    ).joinToString("|")
}
