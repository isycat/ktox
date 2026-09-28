package conformance.genericcall.agenericfunctioncalledwithavalue

fun <T> identity(value: T): T = value

fun probe(): String = "${identity(3)},${identity("a")}"
