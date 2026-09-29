package conformance.collectionsurface.g031buildsetaddaddtominus

private val m = mapOf("a" to 1, "b" to 2)
private val s = setOf(1, 2, 3)

// buildSet { add(1); add(1); add(2) }
private fun p01(): String =
    try {
        (buildSet { add(1); add(1); add(2) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mapOf("a" to 1).map { (k, v) -> k to v + 1 }.toMap()
private fun p02(): String =
    try {
        (mapOf("a" to 1).map { (k, v) -> k to v + 1 }.toMap()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.entries.associate { it.value to it.key }
private fun p03(): String =
    try {
        (m.entries.associate { it.value to it.key }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.entries.joinToString { it.key + "=" + it.value }
private fun p04(): String =
    try {
        (m.entries.joinToString { it.key + "=" + it.value }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.toString()
private fun p05(): String =
    try {
        (m.toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.contains(2)
private fun p06(): String =
    try {
        (s.contains(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// s + 4
private fun p07(): String =
    try {
        (s + 4).toString()
    } catch (e: Exception) {
        "threw"
    }

// s + listOf(3, 9)
private fun p08(): String =
    try {
        (s + listOf(3, 9)).toString()
    } catch (e: Exception) {
        "threw"
    }

// s - 2
private fun p09(): String =
    try {
        (s - 2).toString()
    } catch (e: Exception) {
        "threw"
    }

// s - setOf(1, 2)
private fun p10(): String =
    try {
        (s - setOf(1, 2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.plus(1).size
private fun p11(): String =
    try {
        (s.plus(1).size).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.minus(9)
private fun p12(): String =
    try {
        (s.minus(9)).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
