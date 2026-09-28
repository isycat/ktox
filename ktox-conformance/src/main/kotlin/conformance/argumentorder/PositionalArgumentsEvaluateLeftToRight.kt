package conformance.argumentorder.positionalargumentsevaluatelefttoright

var trace = ""

fun step(name: String): Int {
    trace += name
    return name.length
}

fun taking(a: Int, b: Int, c: Int): String = "$a$b$c"

fun probe(): String {
    val answer = taking(step("a"), step("bb"), step("ccc"))
    return "$trace/$answer"
}
