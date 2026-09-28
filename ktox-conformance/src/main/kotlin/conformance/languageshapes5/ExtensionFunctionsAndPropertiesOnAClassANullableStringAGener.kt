package conformance.languageshapes5.extensionfunctionsandpropertiesonaclassanullablestringagener

import kotlin.math.abs

class Point(val x: Int, val y: Int)

fun Point.manhattan(): Int = abs(x) + abs(y)

val Point.quadrant: Int
    get() = if (x >= 0) (if (y >= 0) 1 else 4) else (if (y >= 0) 2 else 3)

fun String?.orDash(): String = this ?: "-"

fun <T> List<T>.second(): T = this[1]

fun List<Int>.total(): Int = sum()

fun Int.times2(): Int = this * 2

fun probe(): String {
    val p = Point(-3, 4)
    val none: String? = null
    return "" + p.manhattan() + "|" + p.quadrant + "|" + none.orDash() + "," + "x".orDash() + "|" + listOf("a", "b", "c").second() + "|" + listOf(1, 2, 3).total() + "|" + 21.times2()
}
