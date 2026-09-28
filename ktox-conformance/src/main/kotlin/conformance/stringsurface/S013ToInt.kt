package conformance.stringsurface.s013toint

// "5".toInt()
fun probe(): String =
    try {
        ("5".toInt()).toString()
    } catch (e: Exception) {
        "threw"
    }
