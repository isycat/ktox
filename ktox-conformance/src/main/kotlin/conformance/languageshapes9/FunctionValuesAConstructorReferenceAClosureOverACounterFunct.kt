package conformance.languageshapes9.functionvaluesaconstructorreferenceaclosureoveracounterfunct

data class Pt(val x: Int, val y: Int)

fun counter(): () -> Int {
    var n = 0
    return { ++n }
}

fun adder(a: Int): (Int) -> Int = { b -> a + b }

fun curry(f: (Int, Int) -> Int): (Int) -> (Int) -> Int = { a -> { b -> f(a, b) } }

fun build(block: StringBuilder.() -> Unit): String = StringBuilder().apply(block).toString()

fun probe(): String {
    val make = ::Pt
    val p = make(1, 2)
    val c = counter()
    c()
    c()
    val third = c()
    val add5 = adder(5)
    val mul = curry { a, b -> a * b }
    val s =
        build {
            append("x")
            append(3)
        }
    val kept = 10.takeIf { it > 5 }
    val dropped = 10.takeUnless { it > 5 }
    val chain = "abc".let { it.uppercase() }.also { }.run { length }
    val pts = listOf(1, 2).map { Pt(it, it * it) }
    return "" + p + third + add5(10) + mul(6)(7) + s + kept + dropped + chain + pts
}
