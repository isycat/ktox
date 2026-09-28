package conformance.stringsurface.s134abccontainsz

// "abc".contains('z')
fun probe(): String =
    try {
        ("abc".contains('z')).toString()
    } catch (e: Exception) {
        "threw"
    }
