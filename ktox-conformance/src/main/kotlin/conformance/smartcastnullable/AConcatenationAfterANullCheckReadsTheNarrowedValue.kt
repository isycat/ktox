package conformance.smartcastnullable.aconcatenationafteranullcheckreadsthenarrowedvalue

fun tagged(x: Int?): String = if (x != null) "n" + x else "none"

fun probe(): String = tagged(null) + "|" + tagged(4)
