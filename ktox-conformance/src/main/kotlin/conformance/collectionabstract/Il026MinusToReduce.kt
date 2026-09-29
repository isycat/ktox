package conformance.collectionabstract.il026minustoreduce

private val xs: Iterable<Int> = listOf(3, 1, 2)

// xs.minus(1)
private fun p01(): String =
    try {
        (xs.minus(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs - 3
private fun p02(): String =
    try {
        (xs - 3).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.minus(listOf(1, 2))
private fun p03(): String =
    try {
        (xs.minus(listOf(1, 2))).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs - setOf(3)
private fun p04(): String =
    try {
        (xs - setOf(3)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.minusElement(2)
private fun p05(): String =
    try {
        (xs.minusElement(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.onEach { it + 1 }
private fun p06(): String =
    try {
        (xs.onEach { it + 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.partition { it > 1 }
private fun p07(): String =
    try {
        (xs.partition { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.plus(4)
private fun p08(): String =
    try {
        (xs.plus(4)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs + listOf(4, 5)
private fun p09(): String =
    try {
        (xs + listOf(4, 5)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.plus(arrayOf(7))
private fun p10(): String =
    try {
        (xs.plus(arrayOf(7))).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.plusElement(9)
private fun p11(): String =
    try {
        (xs.plusElement(9)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.reduce { acc, x -> acc * 10 + x }
private fun p12(): String =
    try {
        (xs.reduce { acc, x -> acc * 10 + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
