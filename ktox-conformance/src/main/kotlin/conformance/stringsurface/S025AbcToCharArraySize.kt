package conformance.stringsurface.s025abctochararraysize

// "abc".toCharArray().size
fun probe(): String =
    try {
        ("abc".toCharArray().size).toString()
    } catch (e: Exception) {
        "threw"
    }
