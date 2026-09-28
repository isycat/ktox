package conformance.genericcall.agenericfunctioncalledwithalambda

fun <T> attempt(block: () -> T): T = block()

fun probe(): String = "${attempt { 7 }}"
