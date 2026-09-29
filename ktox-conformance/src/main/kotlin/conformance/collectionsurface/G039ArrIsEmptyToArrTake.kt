package conformance.collectionsurface.g039arrisemptytoarrtake

private val arr get() = arrayOf(3, 1, 2)
private val ints get() = intArrayOf(3, 1, 2)

// arr.isEmpty()
private fun p01(): String =
    try {
        (arr.isEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.isNotEmpty()
private fun p02(): String =
    try {
        (arr.isNotEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.any { it > 2 }
private fun p03(): String =
    try {
        (arr.any { it > 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.all { it > 0 }
private fun p04(): String =
    try {
        (arr.all { it > 0 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.count { it > 1 }
private fun p05(): String =
    try {
        (arr.count { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.joinToString("-")
private fun p06(): String =
    try {
        (arr.joinToString("-")).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.plus(4).toList()
private fun p07(): String =
    try {
        (arr.plus(4).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (arr + arrayOf(5, 6)).toList()
private fun p08(): String =
    try {
        ((arr + arrayOf(5, 6)).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.max()
private fun p09(): String =
    try {
        (arr.max()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ints.min()
private fun p10(): String =
    try {
        (ints.min()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.maxOrNull()
private fun p11(): String =
    try {
        (arr.maxOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.take(2)
private fun p12(): String =
    try {
        (arr.take(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
