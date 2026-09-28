package conformance.smartcastnullable.amemberreadafteranullcheckreadsthenarrowedvalue

fun sizeOf(x: String?): Int = if (x != null) x.length else -1

fun probe(): String = "" + sizeOf(null) + "|" + sizeOf("abc")
