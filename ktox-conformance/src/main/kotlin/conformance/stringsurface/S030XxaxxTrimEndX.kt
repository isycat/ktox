package conformance.stringsurface.s030xxaxxtrimendx

// "xxaxx".trimEnd('x')
fun probe(): String =
    try {
        ("xxaxx".trimEnd('x')).toString()
    } catch (e: Exception) {
        "threw"
    }
