package conformance.collectionsurface.g045sqtomutablelistapplytosqzipwithnexttolist

private val sq get() = sequenceOf(3, 1, 2)

// sq.toMutableList().apply { add(0) }
private fun p01(): String =
    try {
        (sq.toMutableList().apply { add(0) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.associateWith { it * 2 }
private fun p02(): String =
    try {
        (sq.associateWith { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.groupBy { it % 2 }
private fun p03(): String =
    try {
        (sq.groupBy { it % 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.maxOrNull()
private fun p04(): String =
    try {
        (sq.maxOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.sumOf { it * 2 }
private fun p05(): String =
    try {
        (sq.sumOf { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.firstOrNull { it > 5 }
private fun p06(): String =
    try {
        (sq.firstOrNull { it > 5 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.elementAt(1)
private fun p07(): String =
    try {
        (sq.elementAt(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.indexOf(1)
private fun p08(): String =
    try {
        (sq.indexOf(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.contains(2)
private fun p09(): String =
    try {
        (sq.contains(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.plus(4).toList()
private fun p10(): String =
    try {
        (sq.plus(4).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.minus(1).toList()
private fun p11(): String =
    try {
        (sq.minus(1).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.zipWithNext().toList()
private fun p12(): String =
    try {
        (sq.zipWithNext().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
