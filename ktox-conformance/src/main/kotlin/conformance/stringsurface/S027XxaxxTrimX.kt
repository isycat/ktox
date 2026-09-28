package conformance.stringsurface.s027xxaxxtrimx

// "xxaxx".trim('x')
fun probe(): String =
    try {
        ("xxaxx".trim('x')).toString()
    } catch (e: Exception) {
        "threw"
    }
