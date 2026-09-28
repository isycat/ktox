package conformance.argumentorder.anoutofordercallinsideabranchkeepsitsturn

var trace = ""

fun step(name: String): Int {
    trace += name
    return name.length
}

fun taking(a: Int, b: Int, c: Int): String = "$a$b$c"

fun probe(): String {
    val answer =
        if (trace.isEmpty()) taking(c = step("x"), a = step("yy"), b = step("zzz")) else "none"
    return "$trace/$answer"
}
