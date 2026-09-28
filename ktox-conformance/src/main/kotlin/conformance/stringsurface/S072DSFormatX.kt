package conformance.stringsurface.s072dsformatx

// "%d-%s".format(1, "x")
fun probe(): String =
    try {
        ("%d-%s".format(1, "x")).toString()
    } catch (e: Exception) {
        "threw"
    }
