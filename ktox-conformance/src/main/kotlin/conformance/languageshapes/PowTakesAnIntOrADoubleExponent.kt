package conformance.languageshapes.powtakesanintoradoubleexponent

import kotlin.math.pow

fun probe(): String = "" + 2.0.pow(3) + "|" + 2.0.pow(0.5).toInt() + "|" + 10.0.pow(-1)
