package conformance.languageshapes10.unaryoperatorsamembernotunaryminusandunaryplusanextensionuna

class Box(val n: Int) {
    operator fun unaryMinus(): Box = Box(-n)

    operator fun unaryPlus(): Box = Box(n + 100)

    operator fun not(): Boolean = n == 0
}

data class Pt(val x: Int, val y: Int)

operator fun Pt.unaryMinus(): Pt = Pt(-x, -y)

fun probe(): String {
    val b = Box(3)
    val zero = Box(0)
    val d = 2.5
    val l = 7L
    val f = 1.5f
    val x = 4
    val m = mapOf("a" to 1)
    val xs = listOf(3, 1, 2)
    val objects = listOf<Any>((-b).n, (+b).n, !zero, !b, (-Box(5)).n, !Box(0), -Pt(1, 2))
    val negations = listOf<Any>(- -d, - -l, - -f, - -x, -(-d), - +d)
    val mapped = listOf<Any>(!m.containsKey("z"), !m.containsKey("a"), -xs.lastIndex, -xs.maxOf { it }, !xs.isEmpty())
    return objects.joinToString(",") + "|" + negations.joinToString(",") + "|" + mapped.joinToString(",")
}
