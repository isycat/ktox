package conformance.nullableconcat.anullpropertyprintsnull

class H(val h: Int?)

fun probe(): String = "x" + H(null).h + "|" + H(4).h
