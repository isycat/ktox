package conformance.stringsurface.s017abrepeat

// "ab".repeat(2)
fun probe(): String =
    try {
        ("ab".repeat(2)).toString()
    } catch (e: Exception) {
        "threw"
    }
