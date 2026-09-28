package conformance.stringsurface.s120auppercasechartostring

// 'a'.uppercaseChar().toString()
fun probe(): String =
    try {
        ('a'.uppercaseChar().toString()).toString()
    } catch (e: Exception) {
        "threw"
    }
