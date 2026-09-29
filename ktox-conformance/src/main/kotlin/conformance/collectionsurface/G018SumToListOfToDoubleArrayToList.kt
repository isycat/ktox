package conformance.collectionsurface.g018sumtolistoftodoublearraytolist

private val xs = listOf(3, 1, 2)

// xs.sum()
private fun p01(): String =
    try {
        (xs.sum()).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(1.5, 2.0).sum()
private fun p02(): String =
    try {
        (listOf(1.5, 2.0).sum()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.sumOf { it * 2 }
private fun p03(): String =
    try {
        (xs.sumOf { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.sumOf { it * 1.5 }
private fun p04(): String =
    try {
        (xs.sumOf { it * 1.5 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.take(2)
private fun p05(): String =
    try {
        (xs.take(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.take(0)
private fun p06(): String =
    try {
        (xs.take(0)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.takeLast(2)
private fun p07(): String =
    try {
        (xs.takeLast(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.takeLastWhile { it < 3 }
private fun p08(): String =
    try {
        (xs.takeLastWhile { it < 3 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.takeWhile { it > 2 }
private fun p09(): String =
    try {
        (xs.takeWhile { it > 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(true, false).toBooleanArray().toList()
private fun p10(): String =
    try {
        (listOf(true, false).toBooleanArray().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toIntArray().toList()
private fun p11(): String =
    try {
        (xs.toIntArray().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(1.5).toDoubleArray().toList()
private fun p12(): String =
    try {
        (listOf(1.5).toDoubleArray().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
