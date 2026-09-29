package conformance.collectionsurface.g028mmapplyputalltommaxbyvalue

private val mm get() = mutableMapOf("a" to 1, "b" to 2)
private val m = mapOf("a" to 1, "b" to 2)

// mm.apply { putAll(mapOf("c" to 3)) }
private fun p01(): String =
    try {
        (mm.apply { putAll(mapOf("c" to 3)) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { putAll(listOf("d" to 4)) }
private fun p02(): String =
    try {
        (mm.apply { putAll(listOf("d" to 4)) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { this["e"] = 5 }
private fun p03(): String =
    try {
        (mm.apply { this["e"] = 5 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { this += "f" to 6 }
private fun p04(): String =
    try {
        (mm.apply { this += "f" to 6 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { this -= "a" }
private fun p05(): String =
    try {
        (mm.apply { this -= "a" }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.putIfAbsent("a", 7)
private fun p06(): String =
    try {
        (mm.putIfAbsent("a", 7)).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { putIfAbsent("q", 7) }
private fun p07(): String =
    try {
        (mm.apply { putIfAbsent("q", 7) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.remove("a")
private fun p08(): String =
    try {
        (mm.remove("a")).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.remove("zz")
private fun p09(): String =
    try {
        (mm.remove("zz")).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { remove("a") }
private fun p10(): String =
    try {
        (mm.apply { remove("a") }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { clear() }
private fun p11(): String =
    try {
        (mm.apply { clear() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.maxBy { it.value }.key
private fun p12(): String =
    try {
        (m.maxBy { it.value }.key).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
