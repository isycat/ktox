package conformance.languageshapes10.extensionoperatorsarithmeticunarynotgetandsetcontainscompare

data class V(val x: Int, val y: Int)

operator fun V.plus(o: V): V = V(x + o.x, y + o.y)

operator fun V.minus(o: V): V = V(x - o.x, y - o.y)

operator fun V.times(k: Int): V = V(x * k, y * k)

operator fun V.unaryMinus(): V = V(-x, -y)

operator fun V.not(): Boolean = x == 0 && y == 0

operator fun V.get(i: Int): Int = if (i == 0) x else y

operator fun V.contains(n: Int): Boolean = x == n || y == n

operator fun V.compareTo(o: V): Int = (x + y) - (o.x + o.y)

operator fun V.invoke(k: Int): Int = x * k + y

operator fun V.inc(): V = V(x + 1, y + 1)

operator fun V.rangeTo(o: V): List<V> = listOf(this, o)

operator fun String.unaryMinus(): String = reversed()

class Bag(val items: MutableList<Int>)

operator fun Bag.plusAssign(n: Int) {
    items.add(n)
}

operator fun Bag.set(i: Int, v: Int) {
    items[i] = v
}

operator fun Bag.get(i: Int): Int = items[i]

fun probe(): String {
    val a = V(1, 2)
    val b = V(3, 4)
    var c = a
    c++
    val bag = Bag(mutableListOf(1))
    bag += 5
    bag[0] = 9
    val arithmetic = listOf<Any>(a + b, b - a, a * 3, -a, !V(0, 0), !a, -"abc", -(a + b))
    val access = listOf<Any>(a[0], a[1], 2 in a, 7 in a, 7 !in a, (a < b), (a > b), a(10), c, (a..b).size, bag.items, bag[1])
    return arithmetic.joinToString(",") + "|" + access.joinToString(",")
}
