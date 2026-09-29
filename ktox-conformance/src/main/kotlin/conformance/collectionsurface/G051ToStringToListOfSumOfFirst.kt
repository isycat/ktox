package conformance.collectionsurface.g051tostringtolistofsumoffirst

private val ps = listOf("a" to 1, "b" to 2)

// (1 to 2).toString()
private fun p01(): String =
    try {
        ((1 to 2).toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// Triple(1, 2, 3).toString()
private fun p02(): String =
    try {
        (Triple(1, 2, 3).toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1 to "a") == (1 to "a")
private fun p03(): String =
    try {
        ((1 to "a") == (1 to "a")).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1 to "a").hashCode() == (1 to "a").hashCode()
private fun p04(): String =
    try {
        ((1 to "a").hashCode() == (1 to "a").hashCode()).toString()
    } catch (e: Exception) {
        "threw"
    }

// Pair(1, 2).let { (a, b) -> a + b }
private fun p05(): String =
    try {
        (Pair(1, 2).let { (a, b) -> a + b }).toString()
    } catch (e: Exception) {
        "threw"
    }

// Triple(1, 2, 3).let { (a, b, c) -> a + b + c }
private fun p06(): String =
    try {
        (Triple(1, 2, 3).let { (a, b, c) -> a + b + c }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ps.map { (k, v) -> k + v }
private fun p07(): String =
    try {
        (ps.map { (k, v) -> k + v }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ps.sortedBy { it.second }.first().first
private fun p08(): String =
    try {
        (ps.sortedBy { it.second }.first().first).toString()
    } catch (e: Exception) {
        "threw"
    }

// ps.toMap().entries.first().key
private fun p09(): String =
    try {
        (ps.toMap().entries.first().key).toString()
    } catch (e: Exception) {
        "threw"
    }

// ps.unzip().first
private fun p10(): String =
    try {
        (ps.unzip().first).toString()
    } catch (e: Exception) {
        "threw"
    }

// ps.maxBy { it.second }.first
private fun p11(): String =
    try {
        (ps.maxBy { it.second }.first).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(1 to 2, 3 to 4).sumOf { it.first * it.second }
private fun p12(): String =
    try {
        (listOf(1 to 2, 3 to 4).sumOf { it.first * it.second }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
