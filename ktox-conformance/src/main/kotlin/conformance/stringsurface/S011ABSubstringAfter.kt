package conformance.stringsurface.s011absubstringafter

// "a_b".substringAfter("_")
fun probe(): String =
    try {
        ("a_b".substringAfter("_")).toString()
    } catch (e: Exception) {
        "threw"
    }
