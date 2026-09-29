package conformance.collectionsurface.g052listoflistoflistoftoemptylistinttostring

private val xs = listOf(3, 1, 2)

// listOf(listOf(1, 2), listOf(3)).map { it.size }
private fun p01(): String =
    try {
        (listOf(listOf(1, 2), listOf(3)).map { it.size }).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(listOf(1, 2), listOf(3)).sumOf { it.sum() }
private fun p02(): String =
    try {
        (listOf(listOf(1, 2), listOf(3)).sumOf { it.sum() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(mapOf("a" to 1)).first()["a"]
private fun p03(): String =
    try {
        (listOf(mapOf("a" to 1)).first()["a"]).toString()
    } catch (e: Exception) {
        "threw"
    }

// mapOf("a" to listOf(1, 2)).getValue("a").last()
private fun p04(): String =
    try {
        (mapOf("a" to listOf(1, 2)).getValue("a").last()).toString()
    } catch (e: Exception) {
        "threw"
    }

// mapOf("a" to listOf(1, 2)).mapValues { it.value.sum() }
private fun p05(): String =
    try {
        (mapOf("a" to listOf(1, 2)).mapValues { it.value.sum() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mapOf("a" to mapOf("b" to 1)).getValue("a").getValue("b")
private fun p06(): String =
    try {
        (mapOf("a" to mapOf("b" to 1)).getValue("a").getValue("b")).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(setOf(1), setOf(1, 2)).map { it.size }
private fun p07(): String =
    try {
        (listOf(setOf(1), setOf(1, 2)).map { it.size }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs == listOf(3, 1, 2)
private fun p08(): String =
    try {
        (xs == listOf(3, 1, 2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs == listOf(1, 2, 3)
private fun p09(): String =
    try {
        (xs == listOf(1, 2, 3)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.hashCode() == listOf(3, 1, 2).hashCode()
private fun p10(): String =
    try {
        (xs.hashCode() == listOf(3, 1, 2).hashCode()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toString()
private fun p11(): String =
    try {
        (xs.toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// emptyList<Int>().toString()
private fun p12(): String =
    try {
        (emptyList<Int>().toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
