package conformance.stringsurface.s118isdigit

// '1'.isDigit()
fun probe(): String =
    try {
        ('1'.isDigit()).toString()
    } catch (e: Exception) {
        "threw"
    }
