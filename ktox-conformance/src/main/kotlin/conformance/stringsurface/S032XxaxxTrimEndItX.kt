package conformance.stringsurface.s032xxaxxtrimenditx

// "xxaxx".trimEnd { it == 'x' }
fun probe(): String =
    try {
        ("xxaxx".trimEnd { it == 'x' }).toString()
    } catch (e: Exception) {
        "threw"
    }
