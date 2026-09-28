package conformance.stringsurface.s104abcdsubstring

// "abcd".substring(1..2)
fun probe(): String =
    try {
        ("abcd".substring(1..2)).toString()
    } catch (e: Exception) {
        "threw"
    }
