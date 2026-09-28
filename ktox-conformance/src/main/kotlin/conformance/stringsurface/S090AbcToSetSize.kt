package conformance.stringsurface.s090abctosetsize

// "abc".toSet().size
fun probe(): String =
    try {
        ("abc".toSet().size).toString()
    } catch (e: Exception) {
        "threw"
    }
