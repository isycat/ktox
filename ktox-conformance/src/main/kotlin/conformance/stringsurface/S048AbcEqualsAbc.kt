package conformance.stringsurface.s048abcequalsabc

// "abc".equals("abc")
fun probe(): String =
    try {
        ("abc".equals("abc")).toString()
    } catch (e: Exception) {
        "threw"
    }
