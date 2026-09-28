package conformance.useroperator.minuscallsthemember

class V3(val x: Int, val y: Int) {
    operator fun plus(o: V3): V3 = V3(x + o.x, y + o.y)
    operator fun minus(o: V3): V3 = V3(x - o.x, y - o.y)
    operator fun times(n: Int): V3 = V3(x * n, y * n)
    override fun toString(): String = "(" + x + "," + y + ")"
}

fun probe(): String = (V3(3, 4) - V3(1, 2)).toString()
