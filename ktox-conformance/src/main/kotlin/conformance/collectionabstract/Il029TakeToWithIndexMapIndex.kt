package conformance.collectionabstract.il029taketowithindexmapindex

private val xs: Iterable<Int> = listOf(3, 1, 2)

// xs.take(0)
private fun p01(): String =
    try {
        (xs.take(0)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.takeWhile { it > 2 }
private fun p02(): String =
    try {
        (xs.takeWhile { it > 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toHashSet().size
private fun p03(): String =
    try {
        (xs.toHashSet().size).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toList()
private fun p04(): String =
    try {
        (xs.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toMutableList().also { it.add(0) }
private fun p05(): String =
    try {
        (xs.toMutableList().also { it.add(0) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toMutableSet().also { it.add(1) }.size
private fun p06(): String =
    try {
        (xs.toMutableSet().also { it.add(1) }.size).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toSet()
private fun p07(): String =
    try {
        (xs.toSet()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.union(listOf(3, 4))
private fun p08(): String =
    try {
        (xs.union(listOf(3, 4))).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.windowed(2)
private fun p09(): String =
    try {
        (xs.windowed(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.windowed(2, 2, true)
private fun p10(): String =
    try {
        (xs.windowed(2, 2, true)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.windowed(2) { it.sum() }
private fun p11(): String =
    try {
        (xs.windowed(2) { it.sum() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.withIndex().map { it.index * it.value }
private fun p12(): String =
    try {
        (xs.withIndex().map { it.index * it.value }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
