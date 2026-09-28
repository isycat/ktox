package conformance.stringsurface.s102abcdefchunkedjointostring

// "abcdef".chunked(2).joinToString("|")
fun probe(): String =
    try {
        ("abcdef".chunked(2).joinToString("|")).toString()
    } catch (e: Exception) {
        "threw"
    }
