package conformance.languageshapes8.dispatchonanynullintdoublestringbooleanstarprojectedlistmapa

fun describeAny(x: Any?): String =
    when (x) {
        null -> "null"
        is Int -> "int" + (x + 1)
        is Double -> "double" + x
        is String -> "str" + x.uppercase()
        is Boolean -> if (x) "yes" else "no"
        is List<*> -> "list" + x.size
        is Map<*, *> -> "map" + x.keys
        is Pair<*, *> -> "pair" + x.first
        else -> "other"
    }

class Opaque

fun probe(): String =
    listOf(1, "hi", true, 2.5, listOf(1, 2), mapOf("k" to 1), Pair("p", 1), null, Opaque()).joinToString(",") { describeAny(it) }
