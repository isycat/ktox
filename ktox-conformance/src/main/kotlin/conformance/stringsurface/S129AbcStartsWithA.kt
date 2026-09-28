package conformance.stringsurface.s129abcstartswitha

// "abc".startsWith('a')
fun probe(): String =
    try {
        ("abc".startsWith('a')).toString()
    } catch (e: Exception) {
        "threw"
    }
