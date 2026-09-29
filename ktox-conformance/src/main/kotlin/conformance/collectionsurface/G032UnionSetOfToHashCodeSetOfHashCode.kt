package conformance.collectionsurface.g032unionsetoftohashcodesetofhashcode

private val s = setOf(1, 2, 3)

// s.union(setOf(9))
private fun p01(): String =
    try {
        (s.union(setOf(9))).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.intersect(setOf(2, 3, 4))
private fun p02(): String =
    try {
        (s.intersect(setOf(2, 3, 4))).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.subtract(setOf(2))
private fun p03(): String =
    try {
        (s.subtract(setOf(2))).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.map { it * 2 }
private fun p04(): String =
    try {
        (s.map { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.filter { it > 1 }
private fun p05(): String =
    try {
        (s.filter { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.first()
private fun p06(): String =
    try {
        (s.first()).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.last()
private fun p07(): String =
    try {
        (s.last()).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.toList()
private fun p08(): String =
    try {
        (s.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.sum()
private fun p09(): String =
    try {
        (s.sum()).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.size
private fun p10(): String =
    try {
        (s.size).toString()
    } catch (e: Exception) {
        "threw"
    }

// s == setOf(3, 2, 1)
private fun p11(): String =
    try {
        (s == setOf(3, 2, 1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.hashCode() == setOf(3, 2, 1).hashCode()
private fun p12(): String =
    try {
        (s.hashCode() == setOf(3, 2, 1).hashCode()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
