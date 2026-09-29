package conformance.collectionsurface.g046sqwithindexmaptogeneratesequencenullint

private val sq get() = sequenceOf(3, 1, 2)

// sq.withIndex().map { it.index + it.value }.toList()
private fun p01(): String =
    try {
        (sq.withIndex().map { it.index + it.value }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.partition { it > 1 }
private fun p02(): String =
    try {
        (sq.partition { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.runningFold(0) { a, x -> a + x }.toList()
private fun p03(): String =
    try {
        (sq.runningFold(0) { a, x -> a + x }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.scan(0) { a, x -> a + x }.toList()
private fun p04(): String =
    try {
        (sq.scan(0) { a, x -> a + x }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.constrainOnce().toList()
private fun p05(): String =
    try {
        (sq.constrainOnce().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.asIterable().toList()
private fun p06(): String =
    try {
        (sq.asIterable().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.iterator().next()
private fun p07(): String =
    try {
        (sq.iterator().next()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.ifEmpty { sequenceOf(9) }.toList()
private fun p08(): String =
    try {
        (sq.ifEmpty { sequenceOf(9) }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// emptySequence<Int>().ifEmpty { sequenceOf(9) }.toList()
private fun p09(): String =
    try {
        (emptySequence<Int>().ifEmpty { sequenceOf(9) }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// generateSequence(1) { it * 2 }.take(4).toList()
private fun p10(): String =
    try {
        (generateSequence(1) { it * 2 }.take(4).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// generateSequence(1) { if (it < 3) it + 1 else null }.toList()
private fun p11(): String =
    try {
        (generateSequence(1) { if (it < 3) it + 1 else null }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// generateSequence { null as Int? }.toList()
private fun p12(): String =
    try {
        (generateSequence { null as Int? }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
