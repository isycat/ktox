package conformance.stringsurface.s010absubstringbefore

// "a_b".substringBefore("_")
fun probe(): String =
    try {
        ("a_b".substringBefore("_")).toString()
    } catch (e: Exception) {
        "threw"
    }
