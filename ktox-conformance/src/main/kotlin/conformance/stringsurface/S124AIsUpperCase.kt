package conformance.stringsurface.s124aisuppercase

// 'A'.isUpperCase()
fun probe(): String =
    try {
        ('A'.isUpperCase()).toString()
    } catch (e: Exception) {
        "threw"
    }
