package conformance.stringsurface.s095abcdefdroplast

// "abcdef".dropLast(2)
fun probe(): String =
    try {
        ("abcdef".dropLast(2)).toString()
    } catch (e: Exception) {
        "threw"
    }
