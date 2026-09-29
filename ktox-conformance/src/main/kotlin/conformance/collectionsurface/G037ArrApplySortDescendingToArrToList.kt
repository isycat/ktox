package conformance.collectionsurface.g037arrapplysortdescendingtoarrtolist

private val arr get() = arrayOf(3, 1, 2)
private val ints get() = intArrayOf(3, 1, 2)

// arr.apply { sortDescending() }.toList()
private fun p01(): String =
    try {
        (arr.apply { sortDescending() }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.apply { sortBy { -it } }.toList()
private fun p02(): String =
    try {
        (arr.apply { sortBy { -it } }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.apply { sortWith(compareBy { -it }) }.toList()
private fun p03(): String =
    try {
        (arr.apply { sortWith(compareBy { -it }) }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.apply { reverse() }.toList()
private fun p04(): String =
    try {
        (arr.apply { reverse() }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.sorted()
private fun p05(): String =
    try {
        (arr.sorted()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.sortedBy { -it }
private fun p06(): String =
    try {
        (arr.sortedBy { -it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.sortedDescending()
private fun p07(): String =
    try {
        (arr.sortedDescending()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.reversed()
private fun p08(): String =
    try {
        (arr.reversed()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.sum()
private fun p09(): String =
    try {
        (arr.sum()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ints.sum()
private fun p10(): String =
    try {
        (ints.sum()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ints.average()
private fun p11(): String =
    try {
        (ints.average()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.toList()
private fun p12(): String =
    try {
        (arr.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
