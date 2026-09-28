package conformance.stringsurface.s130abcstartswithb

// "abc".startsWith('b')
fun probe(): String =
    try {
        ("abc".startsWith('b')).toString()
    } catch (e: Exception) {
        "threw"
    }
