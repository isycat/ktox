package conformance.stringsurface.s121abcfirstcode

// "abc".first().code
fun probe(): String =
    try {
        ("abc".first().code).toString()
    } catch (e: Exception) {
        "threw"
    }
