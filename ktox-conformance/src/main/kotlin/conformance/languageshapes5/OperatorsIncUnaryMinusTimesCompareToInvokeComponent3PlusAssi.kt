package conformance.languageshapes5.operatorsincunaryminustimescomparetoinvokecomponent3plusassi

data class Vec(val x: Int, val y: Int) : Comparable<Vec> {
    operator fun plus(o: Vec) = Vec(x + o.x, y + o.y)

    operator fun minus(o: Vec) = Vec(x - o.x, y - o.y)

    operator fun times(k: Int) = Vec(x * k, y * k)

    operator fun unaryMinus() = Vec(-x, -y)

    operator fun inc() = Vec(x + 1, y + 1)

    override fun compareTo(other: Vec): Int = (x * x + y * y).compareTo(other.x * other.x + other.y * other.y)

    operator fun invoke(scale: Int): String = "" + (x * scale) + "/" + (y * scale)

    operator fun component3(): Int = x + y
}

class Bag {
    val items = mutableListOf<String>()

    operator fun plusAssign(s: String) {
        items.add(s)
    }

    operator fun contains(s: String) = s in items

    operator fun get(i: Int) = items[i]
}

fun probe(): String {
    var v = Vec(1, 2)
    v++
    val w = -(v + Vec(1, 1)) * 2
    val (a, b, c) = Vec(3, 4)
    val bag = Bag()
    bag += "x"
    bag += "y"
    return "" + v + "|" + w + "|" + (Vec(1, 1) < Vec(2, 2)) + (Vec(3, 0) >= Vec(0, 3)) + "|" + Vec(2, 3)(10) + "|" + a + b + c + "|" + ("y" in bag) + ("z" !in bag) + bag[1] + "|" + listOf(Vec(3, 3), Vec(1, 0), Vec(2, 2)).sorted().first() + "|" + (v - Vec(2, 3) == Vec(0, 0))
}
