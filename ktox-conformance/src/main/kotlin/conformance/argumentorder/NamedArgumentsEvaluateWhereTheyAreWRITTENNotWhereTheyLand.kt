package conformance.argumentorder.namedargumentsevaluatewheretheyarewrittennotwheretheyland

var trace = ""

fun step(name: String): Int {
    trace += name
    return name.length
}

fun taking(a: Int, b: Int, c: Int): String = "$a$b$c"

fun probe(): String {
    val answer = taking(c = step("a"), a = step("bb"), b = step("ccc"))
    return "$trace/$answer"
}
