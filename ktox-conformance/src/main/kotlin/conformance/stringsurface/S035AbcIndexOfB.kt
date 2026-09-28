package conformance.stringsurface.s035abcindexofb

// "abc".indexOf("b", 2)
fun probe(): String =
    try {
        ("abc".indexOf("b", 2)).toString()
    } catch (e: Exception) {
        "threw"
    }
