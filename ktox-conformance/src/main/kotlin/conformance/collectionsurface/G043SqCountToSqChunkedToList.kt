package conformance.collectionsurface.g043sqcounttosqchunkedtolist

private val sq get() = sequenceOf(3, 1, 2)

// sq.count()
private fun p01(): String =
    try {
        (sq.count()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.sum()
private fun p02(): String =
    try {
        (sq.sum()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.sorted().toList()
private fun p03(): String =
    try {
        (sq.sorted().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.sortedBy { -it }.toList()
private fun p04(): String =
    try {
        (sq.sortedBy { -it }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.take(2).toList()
private fun p05(): String =
    try {
        (sq.take(2).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.drop(1).toList()
private fun p06(): String =
    try {
        (sq.drop(1).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.takeWhile { it > 2 }.toList()
private fun p07(): String =
    try {
        (sq.takeWhile { it > 2 }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.dropWhile { it > 2 }.toList()
private fun p08(): String =
    try {
        (sq.dropWhile { it > 2 }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.distinct().toList()
private fun p09(): String =
    try {
        (sq.distinct().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.zip(sequenceOf("a", "b")).toList()
private fun p10(): String =
    try {
        (sq.zip(sequenceOf("a", "b")).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.windowed(2).toList()
private fun p11(): String =
    try {
        (sq.windowed(2).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.chunked(2).toList()
private fun p12(): String =
    try {
        (sq.chunked(2).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
