package conformance.runtimeownedmember.animportedkotlinmathfunctionlowersbareandauserfunctionofthen

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.truncate

fun max(a: Int, b: Int): String = "user-max:" + a + "/" + b

class Ruler {
    val min: Int = 7

    fun clamp(): String = "" + min(3, 9) + "/" + min
}

fun probe(): String = "" + truncate(2.7).toInt() + " " + abs(-3) + " " + max(1, 2) + " " + Ruler().clamp()
