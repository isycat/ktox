package conformance.nullablefunctionvalues.anullablefunctioniscalledonceitisknowntobethere

// A nullable function value is called once a null check has narrowed it: a parameter, a local, one with a default.
fun applied(x: Int, f: ((Int) -> Int)?): Int = if (f != null) f(x) else x

fun rendered(xs: List<Int>, render: ((Int) -> String)? = null): String {
    val r = render
    if (r == null) return xs.toString()
    return xs.joinToString("|") { r(it) }
}

fun probe(): String =
    listOf(
        applied(3) { it * 10 }.toString(),
        applied(3, null).toString(),
        rendered(listOf(1, 2)),
        rendered(listOf(1, 2)) { "<$it>" },
    ).joinToString("\n")
