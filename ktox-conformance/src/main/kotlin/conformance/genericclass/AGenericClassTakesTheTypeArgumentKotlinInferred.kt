package conformance.genericclass.agenericclasstakesthetypeargumentkotlininferred

class Box<T>(
    val value: T,
) {
    fun get(): T = value
}

class Pairing<A, B>(
    val first: A,
    val second: B,
) {
    fun describe(): String = "" + first + ":" + second
}

fun probe(): String {
    val intBox = Box(99)
    val strBox = Box("hello")
    val spelled = Box<Int>(7)
    val pairing = Pairing(1, "one")
    return "" + intBox.get() + "|" + strBox.get() + "|" + spelled.get() + "|" + pairing.describe()
}
