package conformance.stringsurface.s009abcdefsubstring

// "abcdef".substring(1, 3)
fun probe(): String =
    try {
        ("abcdef".substring(1, 3)).toString()
    } catch (e: Exception) {
        "threw"
    }
