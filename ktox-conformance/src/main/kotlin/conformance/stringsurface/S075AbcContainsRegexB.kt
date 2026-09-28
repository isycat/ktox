package conformance.stringsurface.s075abccontainsregexb

// "abc".contains(Regex("b"))
fun probe(): String =
    try {
        ("abc".contains(Regex("b"))).toString()
    } catch (e: Exception) {
        "threw"
    }
