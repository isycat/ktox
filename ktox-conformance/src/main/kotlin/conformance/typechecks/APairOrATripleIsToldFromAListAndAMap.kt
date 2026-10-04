package conformance.typechecks.apairoratripleistoldfromalistandamap

// A value held as Any is a Triple, a Pair, a list or a map by what it is, whatever it holds; a list of pairs is a list.
fun kind(x: Any?): String =
    when (x) {
        is Triple<*, *, *> -> "triple"
        is Pair<*, *> -> "pair"
        is List<*> -> "list"
        is Map<*, *> -> "map"
        null -> "null"
        else -> "other"
    }

fun probe(): String =
    listOf(Triple(1, 2, 3), 1 to 2, listOf(1, 2, 3), listOf(1, 2), mapOf(1 to 2), listOf(1 to 2), Triple("a", null, 'c'), null, "x")
        .joinToString("|") { kind(it) }
