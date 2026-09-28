package conformance.stringsurface.s143abcindexofb

// "abc".indexOf('b', 2)
fun probe(): String =
    try {
        ("abc".indexOf('b', 2)).toString()
    } catch (e: Exception) {
        "threw"
    }
