package conformance.collectionabstract.il024mapindexedtomutablelistofinttomaxornull

private val xs: Iterable<Int> = listOf(3, 1, 2)
private val ws: Iterable<String> = listOf("b", "a", "c")

// xs.mapIndexedTo(mutableListOf<Int>()) { i, x -> i + x }
private fun p01(): String =
    try {
        (xs.mapIndexedTo(mutableListOf<Int>()) { i, x -> i + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.mapNotNullTo(mutableListOf<Int>()) { it.takeIf { x -> x > 1 } }
private fun p02(): String =
    try {
        (xs.mapNotNullTo(mutableListOf<Int>()) { it.takeIf { x -> x > 1 } }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.mapIndexedNotNullTo(mutableListOf<Int>()) { i, x -> x.takeIf { i > 0 } }
private fun p03(): String =
    try {
        (xs.mapIndexedNotNullTo(mutableListOf<Int>()) { i, x -> x.takeIf { i > 0 } }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.max()
private fun p04(): String =
    try {
        (xs.max()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.max()
private fun p05(): String =
    try {
        (ws.max()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.maxBy { -it }
private fun p06(): String =
    try {
        (xs.maxBy { -it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.maxByOrNull { -it }
private fun p07(): String =
    try {
        (xs.maxByOrNull { -it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.maxOf { it * 2 }
private fun p08(): String =
    try {
        (xs.maxOf { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.maxOfOrNull { it * 2 }
private fun p09(): String =
    try {
        (xs.maxOfOrNull { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.maxOfWith(compareBy { it.length }) { it + it }
private fun p10(): String =
    try {
        (ws.maxOfWith(compareBy { it.length }) { it + it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.maxOfWithOrNull(reverseOrder()) { it }
private fun p11(): String =
    try {
        (ws.maxOfWithOrNull(reverseOrder()) { it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.maxOrNull()
private fun p12(): String =
    try {
        (xs.maxOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
