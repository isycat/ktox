package conformance.stringsurface.s015todouble

// "1.5".toDouble()
fun probe(): String =
    try {
        ("1.5".toDouble()).toString()
    } catch (e: Exception) {
        "threw"
    }
