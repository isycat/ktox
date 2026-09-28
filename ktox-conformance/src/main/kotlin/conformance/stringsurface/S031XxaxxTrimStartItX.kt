package conformance.stringsurface.s031xxaxxtrimstartitx

// "xxaxx".trimStart { it == 'x' }
fun probe(): String =
    try {
        ("xxaxx".trimStart { it == 'x' }).toString()
    } catch (e: Exception) {
        "threw"
    }
