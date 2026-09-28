package conformance.stringsurface.s070abcorempty

// "abc".orEmpty()
fun probe(): String =
    try {
        ("abc".orEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }
