package conformance.collectionsurface.g041arrgetorelsetobooleanarraytolist

private val arr get() = arrayOf(3, 1, 2)
private val ints get() = intArrayOf(3, 1, 2)

// arr.getOrElse(9) { -1 }
private fun p01(): String =
    try {
        (arr.getOrElse(9) { -1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.elementAtOrNull(1)
private fun p02(): String =
    try {
        (arr.elementAtOrNull(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.single { it == 2 }
private fun p03(): String =
    try {
        (arr.single { it == 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.toIntArray().toList()
private fun p04(): String =
    try {
        (arr.toIntArray().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ints.toTypedArray().toList()
private fun p05(): String =
    try {
        (ints.toTypedArray().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ints.toList()
private fun p06(): String =
    try {
        (ints.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ints.asList()
private fun p07(): String =
    try {
        (ints.asList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arrayOfNulls<Int>(2).toList()
private fun p08(): String =
    try {
        (arrayOfNulls<Int>(2).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// Array(3) { it * it }.toList()
private fun p09(): String =
    try {
        (Array(3) { it * it }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// IntArray(3) { it + 1 }.toList()
private fun p10(): String =
    try {
        (IntArray(3) { it + 1 }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// IntArray(2).toList()
private fun p11(): String =
    try {
        (IntArray(2).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// BooleanArray(2).toList()
private fun p12(): String =
    try {
        (BooleanArray(2).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
