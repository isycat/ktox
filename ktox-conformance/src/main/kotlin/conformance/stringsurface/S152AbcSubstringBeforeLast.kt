package conformance.stringsurface.s152abcsubstringbeforelast

// "abc".substringBeforeLast("")
fun probe(): String =
    try {
        ("abc".substringBeforeLast("")).toString()
    } catch (e: Exception) {
        "threw"
    }
