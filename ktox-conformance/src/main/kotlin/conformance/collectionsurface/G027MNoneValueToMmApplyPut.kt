package conformance.collectionsurface.g027mnonevaluetommapplyput

private val m = mapOf("a" to 1, "b" to 2)
private val mm get() = mutableMapOf("a" to 1, "b" to 2)

// m.none { it.value > 5 }
private fun p01(): String =
    try {
        (m.none { it.value > 5 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.any()
private fun p02(): String =
    try {
        (m.any()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.toList()
private fun p03(): String =
    try {
        (m.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.toMap()
private fun p04(): String =
    try {
        (m.toMap()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.toMutableMap().also { it["c"] = 3 }
private fun p05(): String =
    try {
        (m.toMutableMap().also { it["c"] = 3 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.plus("c" to 3)
private fun p06(): String =
    try {
        (m.plus("c" to 3)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m + mapOf("a" to 9)
private fun p07(): String =
    try {
        (m + mapOf("a" to 9)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m + listOf("c" to 3, "d" to 4)
private fun p08(): String =
    try {
        (m + listOf("c" to 3, "d" to 4)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.minus("a")
private fun p09(): String =
    try {
        (m.minus("a")).toString()
    } catch (e: Exception) {
        "threw"
    }

// m - listOf("a", "b")
private fun p10(): String =
    try {
        (m - listOf("a", "b")).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.put("a", 9)
private fun p11(): String =
    try {
        (mm.put("a", 9)).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { put("c", 3) }
private fun p12(): String =
    try {
        (mm.apply { put("c", 3) }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
