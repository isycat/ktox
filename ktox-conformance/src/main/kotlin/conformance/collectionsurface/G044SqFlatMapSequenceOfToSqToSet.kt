package conformance.collectionsurface.g044sqflatmapsequenceoftosqtoset

private val sq get() = sequenceOf(3, 1, 2)

// sq.flatMap { sequenceOf(it, it) }.toList()
private fun p01(): String =
    try {
        (sq.flatMap { sequenceOf(it, it) }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.mapNotNull { it.takeIf { x -> x > 1 } }.toList()
private fun p02(): String =
    try {
        (sq.mapNotNull { it.takeIf { x -> x > 1 } }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.mapIndexed { i, x -> i * x }.toList()
private fun p03(): String =
    try {
        (sq.mapIndexed { i, x -> i * x }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.filterIndexed { i, _ -> i > 0 }.toList()
private fun p04(): String =
    try {
        (sq.filterIndexed { i, _ -> i > 0 }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.onEach { it + 1 }.toList()
private fun p05(): String =
    try {
        (sq.onEach { it + 1 }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.any { it > 2 }
private fun p06(): String =
    try {
        (sq.any { it > 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.all { it > 0 }
private fun p07(): String =
    try {
        (sq.all { it > 0 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.none { it > 5 }
private fun p08(): String =
    try {
        (sq.none { it > 5 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.fold(0) { a, x -> a + x }
private fun p09(): String =
    try {
        (sq.fold(0) { a, x -> a + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.reduce { a, x -> a * x }
private fun p10(): String =
    try {
        (sq.reduce { a, x -> a * x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.joinToString("-")
private fun p11(): String =
    try {
        (sq.joinToString("-")).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.toSet()
private fun p12(): String =
    try {
        (sq.toSet()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
