package conformance.emittercalleerule.aprogrammembernamedasakotlinmathloweringisthememberbesidethe

import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

class Vec(val x: Double) {
    fun pow(n: Int): String = "pow:" + n

    fun roundToInt(): String = "round"

    fun roundToLong(): String = "roundL"
}

fun probe(): String {
    val v = Vec(2.0)
    val maybe: Vec? = Vec(1.0)
    return v.pow(2) + " " + v.roundToInt() + " " + v.roundToLong() + " " + (maybe?.pow(3) ?: "-") + " " +
        2.0.pow(3).toInt() + " " + 2.6.roundToInt() + " " + sqrt(9.0).toInt()
}
