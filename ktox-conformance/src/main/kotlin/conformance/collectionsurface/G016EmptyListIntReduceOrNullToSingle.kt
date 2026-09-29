package conformance.collectionsurface.g016emptylistintreduceornulltosingle

private val xs = listOf(3, 1, 2)
private val ns = listOf(1, null, 3)

// emptyList<Int>().reduceOrNull { acc, x -> acc + x }
private fun p01(): String =
    try {
        (emptyList<Int>().reduceOrNull { acc, x -> acc + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.reduceIndexedOrNull { i, acc, x -> acc + i + x }
private fun p02(): String =
    try {
        (xs.reduceIndexedOrNull { i, acc, x -> acc + i + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ns.filterNotNull().requireNoNulls()
private fun p03(): String =
    try {
        (ns.filterNotNull().requireNoNulls()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.reversed()
private fun p04(): String =
    try {
        (xs.reversed()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.runningFold(0) { acc, x -> acc + x }
private fun p05(): String =
    try {
        (xs.runningFold(0) { acc, x -> acc + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.runningFoldIndexed(0) { i, acc, x -> acc + i * x }
private fun p06(): String =
    try {
        (xs.runningFoldIndexed(0) { i, acc, x -> acc + i * x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.runningReduce { acc, x -> acc + x }
private fun p07(): String =
    try {
        (xs.runningReduce { acc, x -> acc + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.runningReduceIndexed { i, acc, x -> acc + i * x }
private fun p08(): String =
    try {
        (xs.runningReduceIndexed { i, acc, x -> acc + i * x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.scan(1) { acc, x -> acc * x }
private fun p09(): String =
    try {
        (xs.scan(1) { acc, x -> acc * x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.scanIndexed(1) { i, acc, x -> acc * x + i }
private fun p10(): String =
    try {
        (xs.scanIndexed(1) { i, acc, x -> acc * x + i }).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(7).single()
private fun p11(): String =
    try {
        (listOf(7).single()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.single { it == 2 }
private fun p12(): String =
    try {
        (xs.single { it == 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
