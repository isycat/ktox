package conformance.stringsurface.s119acode

// 'a'.code
fun probe(): String =
    try {
        ('a'.code).toString()
    } catch (e: Exception) {
        "threw"
    }
