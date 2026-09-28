package conformance.stringsurface.s016truetoboolean

// "true".toBoolean()
fun probe(): String =
    try {
        ("true".toBoolean()).toString()
    } catch (e: Exception) {
        "threw"
    }
