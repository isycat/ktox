package conformance.stringsurface.s064toshortornull

// "12".toShortOrNull()
fun probe(): String =
    try {
        ("12".toShortOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }
