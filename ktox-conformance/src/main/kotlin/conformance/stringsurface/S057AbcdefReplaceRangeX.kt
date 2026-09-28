package conformance.stringsurface.s057abcdefreplacerangex

// "abcdef".replaceRange(1, 3, "X")
fun probe(): String =
    try {
        ("abcdef".replaceRange(1, 3, "X")).toString()
    } catch (e: Exception) {
        "threw"
    }
