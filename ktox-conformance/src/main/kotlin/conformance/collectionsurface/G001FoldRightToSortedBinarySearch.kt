package conformance.collectionsurface.g001foldrighttosortedbinarysearch

private val xs = listOf(3, 1, 2)
private val ws = listOf("b", "a", "c")

// xs.foldRight(0) { x, acc -> acc * 10 + x }
private fun p01(): String =
    try {
        (xs.foldRight(0) { x, acc -> acc * 10 + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.foldRightIndexed("") { i, x, acc -> acc + i + x }
private fun p02(): String =
    try {
        (xs.foldRightIndexed("") { i, x, acc -> acc + i + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.reduceRight { x, acc -> acc * 10 + x }
private fun p03(): String =
    try {
        (xs.reduceRight { x, acc -> acc * 10 + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.reduceRightIndexed { i, x, acc -> acc * 10 + x + i }
private fun p04(): String =
    try {
        (xs.reduceRightIndexed { i, x, acc -> acc * 10 + x + i }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.reduceRightOrNull { x, acc -> acc - x }
private fun p05(): String =
    try {
        (xs.reduceRightOrNull { x, acc -> acc - x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// emptyList<Int>().reduceRightOrNull { x, acc -> acc - x }
private fun p06(): String =
    try {
        (emptyList<Int>().reduceRightOrNull { x, acc -> acc - x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.reduceRightIndexedOrNull { i, x, acc -> acc - x - i }
private fun p07(): String =
    try {
        (xs.reduceRightIndexedOrNull { i, x, acc -> acc - x - i }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toCollection(mutableListOf(9))
private fun p08(): String =
    try {
        (xs.toCollection(mutableListOf(9))).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toCollection(mutableSetOf(1))
private fun p09(): String =
    try {
        (xs.toCollection(mutableSetOf(1))).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.toCollection(ArrayList())
private fun p10(): String =
    try {
        (ws.toCollection(ArrayList())).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.sorted().binarySearch(2)
private fun p11(): String =
    try {
        (xs.sorted().binarySearch(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.sorted().binarySearch(5)
private fun p12(): String =
    try {
        (xs.sorted().binarySearch(5)).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
