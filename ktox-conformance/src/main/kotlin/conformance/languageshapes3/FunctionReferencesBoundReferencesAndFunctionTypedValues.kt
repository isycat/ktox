package conformance.languageshapes3.functionreferencesboundreferencesandfunctiontypedvalues

fun twice(n: Int): Int = n * 2

class Fmt(val prefix: String) {
    fun wrap(s: String): String = prefix + s
}

fun compose(f: (Int) -> Int, g: (Int) -> Int): (Int) -> Int = { f(g(it)) }

fun adder(k: Int): (Int) -> Int = { it + k }

fun apply2(x: Int, f: (Int) -> Int): Int = f(f(x))

fun probe(): String {
    val fmt = Fmt("<")
    val ops: List<(Int) -> Int> = listOf(::twice, adder(3), compose(::twice, adder(1)))
    val applied = ops.map { it(5) }.joinToString(",")
    val mapped = listOf(1, 2).map(::twice).joinToString("")
    val bound = listOf("a", "b").map(fmt::wrap).joinToString("")
    var op: (Int, Int) -> Int = { a, b -> a + b }
    val r1 = op(2, 3)
    op = { a, b -> a * b }
    val r2 = op(2, 3)
    return applied + "|" + mapped + "|" + bound + "|" + r1 + r2 + "|" + apply2(1, ::twice) + apply2(1) { it + 10 }
}
