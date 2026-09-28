package conformance.integerdivisionshapes.itoveralistofintsdividesasaninteger

fun probe(): String = listOf(1, 3, 5).map { it / 2 }.joinToString(",")
