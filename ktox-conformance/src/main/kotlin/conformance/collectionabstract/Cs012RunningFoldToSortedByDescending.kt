package conformance.collectionabstract.cs012runningfoldtosortedbydescending

private val xs: Collection<Int> = setOf(3, 1, 2)
private val ws: Collection<String> = setOf("b", "a", "c")

// xs.runningFold(0) { acc, x -> acc + x }
private fun p01(): String =
    try {
        (xs.runningFold(0) { acc, x -> acc + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.runningFoldIndexed(0) { i, acc, x -> acc + i * x }
private fun p02(): String =
    try {
        (xs.runningFoldIndexed(0) { i, acc, x -> acc + i * x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.runningReduce { acc, x -> acc + x }
private fun p03(): String =
    try {
        (xs.runningReduce { acc, x -> acc + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.runningReduceIndexed { i, acc, x -> acc + i * x }
private fun p04(): String =
    try {
        (xs.runningReduceIndexed { i, acc, x -> acc + i * x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.scan(1) { acc, x -> acc * x }
private fun p05(): String =
    try {
        (xs.scan(1) { acc, x -> acc * x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.scanIndexed(1) { i, acc, x -> acc * x + i }
private fun p06(): String =
    try {
        (xs.scanIndexed(1) { i, acc, x -> acc * x + i }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.single { it == 2 }
private fun p07(): String =
    try {
        (xs.single { it == 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.singleOrNull()
private fun p08(): String =
    try {
        (xs.singleOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.singleOrNull { it > 1 }
private fun p09(): String =
    try {
        (xs.singleOrNull { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.sorted()
private fun p10(): String =
    try {
        (xs.sorted()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.sortedBy { it }
private fun p11(): String =
    try {
        (ws.sortedBy { it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.sortedByDescending { it }
private fun p12(): String =
    try {
        (xs.sortedByDescending { it }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
