package conformance.stringsurface.s067abctochararrayconcattostring

// "abc".toCharArray().concatToString()
fun probe(): String =
    try {
        ("abc".toCharArray().concatToString()).toString()
    } catch (e: Exception) {
        "threw"
    }
