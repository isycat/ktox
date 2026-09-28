package conformance.stringsurface.s045fftolong

// "ff".toLong(16)
fun probe(): String =
    try {
        ("ff".toLong(16)).toString()
    } catch (e: Exception) {
        "threw"
    }
