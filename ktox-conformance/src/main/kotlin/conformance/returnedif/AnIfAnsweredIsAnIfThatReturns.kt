package conformance.returnedif.anifansweredisanifthatreturns

class Unit_(val alive: Boolean, val hp: Int)

val Unit_.valid: Unit_?
    get() = if (alive) this else null

fun sign(n: Int): String = if (n < 0) "neg" else if (n == 0) "zero" else "pos"

fun bucket(n: Int): Int =
    when {
        n < 10 -> 1
        n < 100 -> 2
        else -> 3
    }

fun described(u: Unit_): String {
    return if (u.alive) {
        val h = u.hp
        "alive:$h"
    } else {
        "gone"
    }
}

fun nestedWhen(n: Int): String =
    if (n > 0) {
        when (n % 3) {
            0 -> "fizz"
            1 -> "one"
            else -> "other"
        }
    } else {
        "none"
    }

fun maybeNull(flag: Boolean): String? = if (flag) null else "value"

fun falsy(flag: Boolean): Boolean = if (flag) false else true

class Holder(val n: Int) {
    val kind: String
        get() = if (n > 5) "big" else "small"

    fun twice(): Int = if (n > 0) n * 2 else 0
}

fun probe(): String {
    val u = Unit_(true, 7)
    val dead = Unit_(false, 0)
    return "" + u.valid?.hp + dead.valid + sign(-1) + sign(0) + sign(5) + bucket(5) + bucket(50) + bucket(500) +
        described(u) + described(dead) + nestedWhen(3) + nestedWhen(4) + nestedWhen(-1) + maybeNull(true) +
        maybeNull(false) + falsy(true) + falsy(false) + Holder(9).kind + Holder(1).kind + Holder(4).twice()
}
