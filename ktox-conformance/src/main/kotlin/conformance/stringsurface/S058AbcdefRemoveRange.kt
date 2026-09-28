package conformance.stringsurface.s058abcdefremoverange

// "abcdef".removeRange(1, 3)
fun probe(): String =
    try {
        ("abcdef".removeRange(1, 3)).toString()
    } catch (e: Exception) {
        "threw"
    }
