package conformance.languageshapes7.higherorderfunctionsmemberandboundreferencescompositionadefa

import kotlin.math.abs

class Point(val x: Int, val y: Int) {
    fun dist(): Int = abs(x) + abs(y)
    override fun toString(): String = "P" + x + y
}

fun compose(f: (Int) -> Int, g: (Int) -> Int): (Int) -> Int = { g(f(it)) }

fun applyTwice(x: Int, f: (Int) -> Int = { it + 1 }): Int = f(f(x))

fun StringBuilder.tag(s: String): StringBuilder = append("<").append(s).append(">")

fun build(block: StringBuilder.() -> Unit): String = StringBuilder().apply(block).toString()

fun probe(): String {
    val points = listOf(1 to 2, 3 to 4).map { (x, y) -> Point(x, y) }
    val dists = points.map(Point::dist)
    val p = Point(-1, 5)
    val bound = p::dist
    val inc: (Int) -> Int = Int::inc
    val add = { a: Int, b: Int -> a + b }
    val add5 = { x: Int -> add(x, 5) }
    val chain = compose(add5, inc)
    val built = build { tag("a"); tag("b") }
    val fns = mapOf("double" to { x: Int -> x * 2 }, "neg" to { x: Int -> -x })
    val applied = fns.entries.sortedBy { it.key }.joinToString(",") { it.key + it.value(3) }
    val strings = listOf("aa", "b").map(String::length)
    return "" + points + dists + "|" + bound() + inc(1) + chain(1) + "|" + applyTwice(1) + applyTwice(1) { it * 3 } + "|" + built + "|" + applied + strings + "|" + listOf(3, 1, 2).sortedWith(Comparator { a, b -> b - a })
}
