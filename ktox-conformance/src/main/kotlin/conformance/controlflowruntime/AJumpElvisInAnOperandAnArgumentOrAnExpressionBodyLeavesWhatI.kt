package conformance.controlflowruntime.ajumpelvisinanoperandanargumentoranexpressionbodyleaveswhati

fun describe(x: String?): String {
    return "v=" + (x ?: return "none")
}

fun odd(x: Int): Int? {
    if (x % 2 == 0) return null
    return x
}

fun total(xs: List<Int>): Int {
    var sum = 0
    for (x in xs) {
        sum += odd(x) ?: continue
    }
    return sum
}

fun untilEven(xs: List<Int>): Int {
    var sum = 0
    for (x in xs) {
        sum += odd(x) ?: break
    }
    return sum
}

fun pair(a: Int?, b: Int?): Int = maxOf(a ?: return -1, b ?: return -2)

fun probe(): String {
    val a = "${describe("3")},${describe(null)}"
    val b = total(listOf(1, 2, 3))
    val c = untilEven(listOf(1, 3, 4, 5))
    val d = "${pair(1, 2)},${pair(null, 2)},${pair(1, null)}"
    return "$a|$b|$c|$d"
}
