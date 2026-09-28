package conformance.stringreplaceedge.replaceandreplacefirstanswerwhatkotlinanswersattheedges

fun probe(): String {
    val abc = "abc"
    val ab = "ab"
    val empty = ""
    val mixed = "aXbX"
    val dotted = "a.b.c"
    val percent = "a%b"
    val aaa = "aaa"
    val nothing = ""
    val off = false
    val on = true
    return listOf(
        abc.replace("", "-"),
        empty.replace("", "-"),
        mixed.replace("x", "-", ignoreCase = true),
        mixed.replace("", "-", ignoreCase = true),
        mixed.replace('x', '-', ignoreCase = true),
        dotted.replace(".", ""),
        percent.replace("%", "%%"),
        aaa.replace("aa", "b"),
        abc.replaceFirst("", "-"),
        empty.replaceFirst("", "-"),
        mixed.replaceFirst("x", "-", ignoreCase = true),
        dotted.replaceFirst('.', '-'),
        mixed.replaceFirst('x', '-', ignoreCase = true),
        mixed.replace("x", "-", ignoreCase = off),
        mixed.replace("x", "-", ignoreCase = on),
        ab.replace(nothing, "-"),
    ).joinToString("|")
}
