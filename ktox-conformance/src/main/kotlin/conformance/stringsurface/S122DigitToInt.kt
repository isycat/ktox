package conformance.stringsurface.s122digittoint

// '7'.digitToInt()
fun probe(): String =
    try {
        ('7'.digitToInt()).toString()
    } catch (e: Exception) {
        "threw"
    }
