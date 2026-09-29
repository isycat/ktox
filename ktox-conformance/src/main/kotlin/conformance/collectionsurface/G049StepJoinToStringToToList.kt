package conformance.collectionsurface.g049stepjointostringtotolist

// ('a'..'e' step 2).joinToString("")
private fun p01(): String =
    try {
        (('a'..'e' step 2).joinToString("")).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1L..3L).sum()
private fun p02(): String =
    try {
        ((1L..3L).sum()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).any { it > 2 }
private fun p03(): String =
    try {
        ((1..3).any { it > 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).first()
private fun p04(): String =
    try {
        ((1..3).first()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).last()
private fun p05(): String =
    try {
        ((1..3).last()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..0).firstOrNull()
private fun p06(): String =
    try {
        ((1..0).firstOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..10).chunked(4)
private fun p07(): String =
    try {
        ((1..10).chunked(4)).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..4).windowed(2)
private fun p08(): String =
    try {
        ((1..4).windowed(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).zip(4..6)
private fun p09(): String =
    try {
        ((1..3).zip(4..6)).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).toSet()
private fun p10(): String =
    try {
        ((1..3).toSet()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).associateWith { it * it }
private fun p11(): String =
    try {
        ((1..3).associateWith { it * it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// (0..<3).toList()
private fun p12(): String =
    try {
        ((0..<3).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
