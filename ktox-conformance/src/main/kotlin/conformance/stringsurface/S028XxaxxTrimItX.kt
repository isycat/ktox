package conformance.stringsurface.s028xxaxxtrimitx

// "xxaxx".trim { it == 'x' }
fun probe(): String =
    try {
        ("xxaxx".trim { it == 'x' }).toString()
    } catch (e: Exception) {
        "threw"
    }
