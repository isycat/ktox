package conformance.stringsurface.s097abcdefdroplast

// "abcdef".dropLast(0)
fun probe(): String =
    try {
        ("abcdef".dropLast(0)).toString()
    } catch (e: Exception) {
        "threw"
    }
