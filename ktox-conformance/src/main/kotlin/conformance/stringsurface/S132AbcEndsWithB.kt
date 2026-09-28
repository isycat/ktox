package conformance.stringsurface.s132abcendswithb

// "abc".endsWith('b')
fun probe(): String =
    try {
        ("abc".endsWith('b')).toString()
    } catch (e: Exception) {
        "threw"
    }
