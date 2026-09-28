package conformance.integerdivisionshapes.afoldstwoparametersdivideasintegers

fun probe(): String = listOf(4, 6).fold(0) { acc, x -> acc + x / 2 }.toString()
