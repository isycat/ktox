package conformance.stringsurface.s148absubstringbefore

// "a_b".substringBefore('_')
fun probe(): String =
    try {
        ("a_b".substringBefore('_')).toString()
    } catch (e: Exception) {
        "threw"
    }
