package conformance.languageshapes2.letwithanelvisrunanswerseitherbranch

fun describe(x: Int?): String = x?.let { "n" + it } ?: run { "none" }

fun probe(): String = describe(3) + "|" + describe(null) + "|" + (null as String?)?.length.toString()
