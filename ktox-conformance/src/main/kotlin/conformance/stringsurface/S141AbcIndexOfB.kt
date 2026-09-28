package conformance.stringsurface.s141abcindexofb

// "abc".indexOf('b')
fun probe(): String =
    try {
        ("abc".indexOf('b')).toString()
    } catch (e: Exception) {
        "threw"
    }
