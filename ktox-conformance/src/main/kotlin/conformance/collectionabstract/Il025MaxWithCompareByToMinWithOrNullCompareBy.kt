package conformance.collectionabstract.il025maxwithcomparebytominwithornullcompareby

private val ws: Iterable<String> = listOf("b", "a", "c")
private val xs: Iterable<Int> = listOf(3, 1, 2)

// ws.maxWith(compareBy { it })
private fun p01(): String =
    try {
        (ws.maxWith(compareBy { it })).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.maxWithOrNull(reverseOrder())
private fun p02(): String =
    try {
        (ws.maxWithOrNull(reverseOrder())).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.min()
private fun p03(): String =
    try {
        (xs.min()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.minBy { -it }
private fun p04(): String =
    try {
        (xs.minBy { -it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.minByOrNull { -it }
private fun p05(): String =
    try {
        (xs.minByOrNull { -it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.minOf { it * 2 }
private fun p06(): String =
    try {
        (xs.minOf { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.minOfOrNull { it * 2 }
private fun p07(): String =
    try {
        (xs.minOfOrNull { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.minOfWith(reverseOrder()) { it }
private fun p08(): String =
    try {
        (ws.minOfWith(reverseOrder()) { it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.minOfWithOrNull(compareBy { it }) { it }
private fun p09(): String =
    try {
        (ws.minOfWithOrNull(compareBy { it }) { it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.minOrNull()
private fun p10(): String =
    try {
        (xs.minOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.minWith(reverseOrder())
private fun p11(): String =
    try {
        (ws.minWith(reverseOrder())).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.minWithOrNull(compareBy { it })
private fun p12(): String =
    try {
        (ws.minWithOrNull(compareBy { it })).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
