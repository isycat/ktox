package conformance.mathlog.alogarithmtakesitsbase

import kotlin.math.log
import kotlin.math.roundToLong

// kotlin.math's log(x, base) is the logarithm in that base, and NaN for a base that is not positive or is one.
fun probe(): String =
    listOf(log(8.0, 2.0), log(1000.0, 10.0), log(9.0, 3.0), log(2.0, 4.0)).map { (it * 1_000_000).roundToLong() }.toString() +
        listOf(log(8.0, 1.0).isNaN(), log(8.0, -2.0).isNaN(), log(8.0, 0.0).isNaN())
