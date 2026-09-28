package conformance.stringsurface.s114abzipcdsize

// "ab".zip("cd").size
fun probe(): String =
    try {
        ("ab".zip("cd").size).toString()
    } catch (e: Exception) {
        "threw"
    }
