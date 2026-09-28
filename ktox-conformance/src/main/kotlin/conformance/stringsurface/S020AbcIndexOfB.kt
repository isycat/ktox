package conformance.stringsurface.s020abcindexofb

// "abc".indexOf("b")
fun probe(): String =
    try {
        ("abc".indexOf("b")).toString()
    } catch (e: Exception) {
        "threw"
    }
