package conformance.stringsurface.s111firstornulltostring

// "".firstOrNull()?.toString()
fun probe(): String =
    try {
        ("".firstOrNull()?.toString()).toString()
    } catch (e: Exception) {
        "threw"
    }
