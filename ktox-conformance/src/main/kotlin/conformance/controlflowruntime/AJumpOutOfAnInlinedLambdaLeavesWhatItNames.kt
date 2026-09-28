package conformance.controlflowruntime.ajumpoutofaninlinedlambdaleaveswhatitnames

var trail = ""

inline fun each(xs: List<Int>, block: (Int) -> Unit) {
    for (x in xs) block(x)
}

fun firstOver(xs: List<Int>, limit: Int): Int {
    each(xs) { x -> if (x > limit) return x }
    return -1
}

fun firstNegative(xs: List<Int>): String {
    xs.forEach { if (it < 0) return "neg:$it" }
    return "none"
}

fun viaLet(v: Int?): Int {
    v?.let { if (it > 0) return it * 2; it }
    return 0
}

fun sum(rows: List<List<Int>>): Int {
    var total = 0
    rows.forEach row@{ row ->
        row.forEach { v ->
            if (v < 0) return -1
            if (v == 0) return@row
            total += v
        }
        total += 10
    }
    return total
}

fun loops(): Int {
    var n = 0
    for (x in listOf(1, 2, 3)) {
        listOf(5, 6, 7).forEach { y ->
            if (y == 6) continue
            if (x == 3) break
            n += 1
        }
        n += 100
    }
    return n
}

fun guarded(xs: List<Int>): String {
    try {
        xs.forEach {
            try {
                if (it == 7) return "found"
            } catch (e: Exception) {
                return "swallowed"
            } finally {
                trail += "f"
            }
        }
    } catch (e: Exception) {
        return "caught"
    }
    return "missing"
}

fun depth(n: Int): Int {
    listOf(n).forEach { if (it <= 0) return 0 }
    listOf(n).forEach { return 1 + depth(it - 1) }
    return -100
}

class Shelf(val xs: List<Int>) {
    val firstBig: Int
        get() {
            xs.forEach { if (it > 4) return it }
            return -1
        }
}

fun pick(xs: List<Int>): Int = run outer@{
    xs.forEach { if (it > 4) return@outer it }
    0
}

fun probe(): String {
    val a = firstOver(listOf(1, 3, 5), 2)
    val b = firstNegative(listOf(4, -2))
    val c = viaLet(21)
    val d = sum(listOf(listOf(1, 0, 5), listOf(2)))
    val e = sum(listOf(listOf(1), listOf(-3)))
    val f = loops()
    val g = guarded(listOf(7))
    val t = trail
    val h = depth(3)
    val i = Shelf(listOf(1, 5, 9)).firstBig
    val j = pick(listOf(1, 5, 9))
    return "$a|$b|$c|$d|$e|$f|$g|$t|$h|$i|$j"
}
