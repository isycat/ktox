package conformance.charchecks.acharheldasanyisachar

// A Char held as Any is a Char to `is`, a `when` and a cast, and nothing else is: not a String of more characters, a
// number or a list.
fun kind(v: Any?): String =
    when (v) {
        is Char -> "char:$v"
        is String -> "string:$v"
        is Int -> "int:$v"
        else -> "other"
    }

fun probe(): String {
    val chars: List<Any> = listOf('a', "bc", 3, listOf('x'))
    return listOf(
        kind('a'),
        kind("bc"),
        kind(3),
        kind(null),
        kind(listOf('x')),
        ('z' as Any) is Char,
        (5 as Any) is Char,
        ("long" as Any) !is Char,
        (chars[0] as? Char)?.uppercaseChar(),
        chars.count { it is Char },
    ).joinToString(" ")
}
