package conformance.stringsurface.s029xxaxxtrimstartx

// "xxaxx".trimStart('x')
fun probe(): String =
    try {
        ("xxaxx".trimStart('x')).toString()
    } catch (e: Exception) {
        "threw"
    }
