package conformance.collectionsurface.g035emptysetinttostringtoarrlastindex

private val s = setOf(1, 2, 3)
private val arr get() = arrayOf(3, 1, 2)

// emptySet<Int>().toString()
private fun p01(): String =
    try {
        (emptySet<Int>().toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.maxOrNull()
private fun p02(): String =
    try {
        (s.maxOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.reversed()
private fun p03(): String =
    try {
        (s.reversed()).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.drop(1)
private fun p04(): String =
    try {
        (s.drop(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.take(2)
private fun p05(): String =
    try {
        (s.take(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.distinct()
private fun p06(): String =
    try {
        (s.distinct()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.size
private fun p07(): String =
    try {
        (arr.size).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr[1]
private fun p08(): String =
    try {
        (arr[1]).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.apply { this[0] = 9 }.toList()
private fun p09(): String =
    try {
        (arr.apply { this[0] = 9 }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.apply { set(1, 7) }.toList()
private fun p10(): String =
    try {
        (arr.apply { set(1, 7) }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.indices
private fun p11(): String =
    try {
        (arr.indices).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.lastIndex
private fun p12(): String =
    try {
        (arr.lastIndex).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
