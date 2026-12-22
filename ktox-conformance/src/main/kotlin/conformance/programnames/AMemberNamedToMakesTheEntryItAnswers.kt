package conformance.programnames.amembernamedtomakestheentryitanswers

class E(
    val v: Int,
) {
    infix fun to(n: Int): Pair<String, Int> = Pair("k" + v, n * 10)
}

fun Double.pow(s: String): String = "" + this + s

fun probe(): String {
    val m = mapOf(E(1) to 3, E(2) to 4)
    val e = E(9)
    return "" + m["k1"] + m["k2"] + mapOf(e to 5)["k9"] + 2.5.pow("s")
}
