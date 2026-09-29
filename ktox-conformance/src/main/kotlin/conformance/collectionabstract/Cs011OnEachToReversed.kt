package conformance.collectionabstract.cs011oneachtoreversed

private val xs: Collection<Int> = setOf(3, 1, 2)

// xs.onEach { it + 1 }
private fun p01(): String =
    try {
        (xs.onEach { it + 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { var t = 0; xs.onEachIndexed { i, x -> t += i * x }.size + t }
private fun p02(): String =
    try {
        (run { var t = 0; xs.onEachIndexed { i, x -> t += i * x }.size + t }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.partition { it > 1 }
private fun p03(): String =
    try {
        (xs.partition { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.plus(4)
private fun p04(): String =
    try {
        (xs.plus(4)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs + listOf(4, 5)
private fun p05(): String =
    try {
        (xs + listOf(4, 5)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.plus(arrayOf(7))
private fun p06(): String =
    try {
        (xs.plus(arrayOf(7))).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.plusElement(9)
private fun p07(): String =
    try {
        (xs.plusElement(9)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.reduce { acc, x -> acc * 10 + x }
private fun p08(): String =
    try {
        (xs.reduce { acc, x -> acc * 10 + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.reduceIndexed { i, acc, x -> acc + i * x }
private fun p09(): String =
    try {
        (xs.reduceIndexed { i, acc, x -> acc + i * x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.reduceOrNull { acc, x -> acc + x }
private fun p10(): String =
    try {
        (xs.reduceOrNull { acc, x -> acc + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.reduceIndexedOrNull { i, acc, x -> acc + i + x }
private fun p11(): String =
    try {
        (xs.reduceIndexedOrNull { i, acc, x -> acc + i + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.reversed()
private fun p12(): String =
    try {
        (xs.reversed()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
