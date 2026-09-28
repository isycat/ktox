package conformance.stringsurface.s074abcmatchesregexac

// "abc".matches(Regex("a.c"))
fun probe(): String =
    try {
        ("abc".matches(Regex("a.c"))).toString()
    } catch (e: Exception) {
        "threw"
    }
