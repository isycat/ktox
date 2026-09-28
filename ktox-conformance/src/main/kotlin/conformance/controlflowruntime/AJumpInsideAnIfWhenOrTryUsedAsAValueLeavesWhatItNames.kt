package conformance.controlflowruntime.ajumpinsideanifwhenortryusedasavalueleaveswhatitnames

fun pick(ok: Boolean): Int {
    val x: Int = if (ok) 1 else { val t = 5; return -t }
    return x + 1
}

fun code(k: Int): Int {
    val s = when (k) {
        0 -> 10
        1 -> { val q = 2; return 20 + q }
        else -> 30
    }
    return s + 1
}

fun firstTens(): Int {
    var n = 0
    for (x in listOf(1, 2, 3)) {
        val d = when (x) {
            2 -> break
            else -> x * 10
        }
        n += d
    }
    return n
}

fun skipTwo(): Int {
    var n = 0
    for (x in listOf(1, 2, 3)) {
        val d = if (x == 2) { val z = 1; continue } else x
        n += d
    }
    return n
}

fun parsed(k: Int): Int {
    val v = try {
        if (k < 0) return -5
        k * 2
    } catch (e: IllegalStateException) {
        0
    }
    return v + 1
}

fun upToTwo(): Int {
    var n = 0
    for (x in listOf(1, 2, 3)) {
        val d = try { if (x == 2) break; x } catch (e: IllegalStateException) { 0 }
        n += d
    }
    return n
}

fun chosen(k: Int): Int {
    return when (k) {
        0 -> 100
        else -> { if (k < 0) return -100; k }
    }
}

fun sign(v: Int): Int = if (v < 0) return -1 else v

fun doubledOrZero(xs: List<Int>): String = xs.map { if (it < 0) return@map 0 else it * 2 }.joinToString(",")

fun viaRun(k: Int): Int {
    var seen = 0
    run {
        when (k) {
            0 -> 5
            else -> { if (k < 0) return -7; seen = k; k }
        }
    }
    return seen + 1
}

fun fail(message: String): Nothing {
    throw IllegalStateException(message)
}

fun strict(k: Int): Int {
    val s = when (k) {
        0 -> 10
        1 -> return 21
        else -> fail("bad")
    }
    return s
}

fun probe(): String {
    val a = "${pick(true)},${pick(false)}"
    val b = "${code(0)},${code(1)},${code(7)}"
    val c = firstTens()
    val d = skipTwo()
    val e = "${parsed(3)},${parsed(-1)}"
    val f = upToTwo()
    val g = "${chosen(0)},${chosen(-3)},${chosen(4)}"
    val h = "${sign(-4)},${sign(4)}"
    val i = doubledOrZero(listOf(1, -2, 3))
    val j = "${viaRun(0)},${viaRun(-2)},${viaRun(3)}"
    val k = "${strict(0)},${strict(1)}"
    return "$a|$b|$c|$d|$e|$f|$g|$h|$i|$j|$k"
}
