package conformance.stringsurface.s115abcwithindexcount

// "abc".withIndex().count()
fun probe(): String =
    try {
        ("abc".withIndex().count()).toString()
    } catch (e: Exception) {
        "threw"
    }
