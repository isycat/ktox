package conformance.stringsurface.s093abcdefdrop

// "abcdef".drop(2)
fun probe(): String =
    try {
        ("abcdef".drop(2)).toString()
    } catch (e: Exception) {
        "threw"
    }
