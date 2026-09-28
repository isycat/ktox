package conformance.stringsurface.s153abcsubstringafterlast

// "abc".substringAfterLast("")
fun probe(): String =
    try {
        ("abc".substringAfterLast("")).toString()
    } catch (e: Exception) {
        "threw"
    }
