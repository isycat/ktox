package conformance.stringsurface.s126alowercasechartostring

// 'A'.lowercaseChar().toString()
fun probe(): String =
    try {
        ('A'.lowercaseChar().toString()).toString()
    } catch (e: Exception) {
        "threw"
    }
