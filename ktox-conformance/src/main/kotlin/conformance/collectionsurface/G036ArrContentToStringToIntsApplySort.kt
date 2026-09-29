package conformance.collectionsurface.g036arrcontenttostringtointsapplysort

private val arr get() = arrayOf(3, 1, 2)
private val ints get() = intArrayOf(3, 1, 2)

// arr.contentToString()
private fun p01(): String =
    try {
        (arr.contentToString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ints.contentToString()
private fun p02(): String =
    try {
        (ints.contentToString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.contentEquals(arrayOf(3, 1, 2))
private fun p03(): String =
    try {
        (arr.contentEquals(arrayOf(3, 1, 2))).toString()
    } catch (e: Exception) {
        "threw"
    }

// ints.contentEquals(intArrayOf(3, 1, 2))
private fun p04(): String =
    try {
        (ints.contentEquals(intArrayOf(3, 1, 2))).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.contentHashCode() == arrayOf(3, 1, 2).contentHashCode()
private fun p05(): String =
    try {
        (arr.contentHashCode() == arrayOf(3, 1, 2).contentHashCode()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.copyOf().toList()
private fun p06(): String =
    try {
        (arr.copyOf().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.copyOf(5).toList()
private fun p07(): String =
    try {
        (arr.copyOf(5).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ints.copyOf(5).toList()
private fun p08(): String =
    try {
        (ints.copyOf(5).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.copyOfRange(1, 3).toList()
private fun p09(): String =
    try {
        (arr.copyOfRange(1, 3).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.apply { fill(0) }.toList()
private fun p10(): String =
    try {
        (arr.apply { fill(0) }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.apply { sort() }.toList()
private fun p11(): String =
    try {
        (arr.apply { sort() }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ints.apply { sort() }.toList()
private fun p12(): String =
    try {
        (ints.apply { sort() }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
