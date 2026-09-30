package conformance.mapkeysfromone.g006mmapoftommputifabsent

private val m = mapOf(1 to 10, 2 to 20)
private val mm get() = mutableMapOf(1 to 10, 2 to 20)

// run { var x = m; x += mapOf(3 to 30); x }
private fun p01(): String =
    try {
        (run { var x = m; x += mapOf(3 to 30); x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { var x = m; x -= 1; x }
private fun p02(): String =
    try {
        (run { var x = m; x -= 1; x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.put(1, 90)
private fun p03(): String =
    try {
        (mm.put(1, 90)).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { put(3, 30) }
private fun p04(): String =
    try {
        (mm.apply { put(3, 30) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { putAll(mapOf(3 to 30)) }
private fun p05(): String =
    try {
        (mm.apply { putAll(mapOf(3 to 30)) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { putAll(listOf(4 to 40)) }
private fun p06(): String =
    try {
        (mm.apply { putAll(listOf(4 to 40)) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { this[5] = 50 }
private fun p07(): String =
    try {
        (mm.apply { this[5] = 50 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { this += 6 to 60 }
private fun p08(): String =
    try {
        (mm.apply { this += 6 to 60 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { this += mapOf(7 to 70) }
private fun p09(): String =
    try {
        (mm.apply { this += mapOf(7 to 70) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { this -= 1 }
private fun p10(): String =
    try {
        (mm.apply { this -= 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { this -= listOf(1, 2) }
private fun p11(): String =
    try {
        (mm.apply { this -= listOf(1, 2) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.putIfAbsent(1, 70)
private fun p12(): String =
    try {
        (mm.putIfAbsent(1, 70)).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
