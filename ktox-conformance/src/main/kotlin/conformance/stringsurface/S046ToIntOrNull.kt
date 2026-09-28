package conformance.stringsurface.s046tointornull

// "2147483648".toIntOrNull()
fun probe(): String =
    try {
        ("2147483648".toIntOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }
