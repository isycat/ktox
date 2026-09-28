package conformance.stringsurface.s131abcendswithc

// "abc".endsWith('c')
fun probe(): String =
    try {
        ("abc".endsWith('c')).toString()
    } catch (e: Exception) {
        "threw"
    }
