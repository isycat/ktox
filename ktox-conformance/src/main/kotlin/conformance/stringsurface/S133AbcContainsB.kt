package conformance.stringsurface.s133abccontainsb

// "abc".contains('b')
fun probe(): String =
    try {
        ("abc".contains('b')).toString()
    } catch (e: Exception) {
        "threw"
    }
