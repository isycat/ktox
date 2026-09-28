package conformance.emittercalleerule.adottedcalltoaprogrammembernamedtoisthememberneverthepairlow

class Ev(val n: Int) {
    infix fun to(x: Int): String = "ev:" + n + ":" + x
}

fun probe(): String {
    val e = Ev(1)
    val m: Ev? = Ev(2)
    val p = 3 to 4
    val q = 5.to(6)
    return e.to(3) + " " + (e to 4) + " " + (m?.to(8) ?: "-") + " " + p.first + "," + p.second + " " +
        q.first + "," + q.second + " " + mapOf(1 to "a")[1]
}
