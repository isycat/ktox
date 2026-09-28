package conformance.languageshapes2.operatorsoverloadonaclass

class Vec(val x: Int, val y: Int) : Comparable<Vec> {
    operator fun plus(o: Vec): Vec = Vec(x + o.x, y + o.y)
    operator fun times(k: Int): Vec = Vec(x * k, y * k)
    operator fun unaryMinus(): Vec = Vec(-x, -y)
    operator fun get(i: Int): Int = if (i == 0) x else y
    operator fun invoke(): String = "" + x + "/" + y
    override fun compareTo(other: Vec): Int = (x * x + y * y) - (other.x * other.x + other.y * other.y)
}

fun probe(): String {
    val v = Vec(1, 2) + Vec(3, 4) * 2
    val w = -v
    return v() + "|" + w[0] + "|" + w[1] + "|" + (Vec(1, 1) < Vec(2, 2)) + "|" + (Vec(3, 0) >= Vec(0, 3))
}
