package conformance.integerdivisionshapes.thisinanumericextensiondividesasaninteger

fun Int.halved(): Int = this / 2

fun probe(): String = 7.halved().toString()
