package conformance.languageshapes3.extensionfunctionsandpropertiesonownandstdlibtypes

class Vec(val x: Int, val y: Int)

fun Vec.len2(): Int = x * x + y * y

val Vec.sum: Int get() = x + y

fun String.shout(): String = uppercase() + "!"

val String.initials: String get() = split(" ").joinToString("") { it.take(1) }

fun List<Int>.second(): Int = this[1]

fun Int.times2(): Int = this * 2

fun <T> List<T>.penultimate(): T = this[size - 2]

fun probe(): String {
    val v = Vec(3, 4)
    return "" + v.len2() + v.sum + "|" + "hi there".shout() + "|" + "ada lovelace".initials + "|" + listOf(4, 5, 6).second() + 7.times2() + listOf("p", "q", "r").penultimate()
}
