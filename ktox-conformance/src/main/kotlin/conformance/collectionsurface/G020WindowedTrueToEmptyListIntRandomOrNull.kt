package conformance.collectionsurface.g020windowedtruetoemptylistintrandomornull

private val xs = listOf(3, 1, 2)
private val ws = listOf("b", "a", "c")

// xs.windowed(2, 2, true)
private fun p01(): String =
    try {
        (xs.windowed(2, 2, true)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.windowed(2) { it.sum() }
private fun p02(): String =
    try {
        (xs.windowed(2) { it.sum() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.withIndex().map { it.index * it.value }
private fun p03(): String =
    try {
        (xs.withIndex().map { it.index * it.value }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.withIndex().toList()
private fun p04(): String =
    try {
        (xs.withIndex().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.zip(ws)
private fun p05(): String =
    try {
        (xs.zip(ws)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.zip(ws) { a, b -> b + a }
private fun p06(): String =
    try {
        (xs.zip(ws) { a, b -> b + a }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.zipWithNext()
private fun p07(): String =
    try {
        (xs.zipWithNext()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.zipWithNext { a, b -> a - b }
private fun p08(): String =
    try {
        (xs.zipWithNext { a, b -> a - b }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.shuffled().sorted()
private fun p09(): String =
    try {
        (xs.shuffled().sorted()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.random() in xs
private fun p10(): String =
    try {
        (xs.random() in xs).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.randomOrNull() != null
private fun p11(): String =
    try {
        (xs.randomOrNull() != null).toString()
    } catch (e: Exception) {
        "threw"
    }

// emptyList<Int>().randomOrNull()
private fun p12(): String =
    try {
        (emptyList<Int>().randomOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
