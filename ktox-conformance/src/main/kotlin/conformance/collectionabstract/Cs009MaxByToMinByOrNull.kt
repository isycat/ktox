package conformance.collectionabstract.cs009maxbytominbyornull

private val xs: Collection<Int> = setOf(3, 1, 2)
private val ws: Collection<String> = setOf("b", "a", "c")

// xs.maxBy { -it }
private fun p01(): String =
    try {
        (xs.maxBy { -it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.maxByOrNull { -it }
private fun p02(): String =
    try {
        (xs.maxByOrNull { -it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.maxOf { it * 2 }
private fun p03(): String =
    try {
        (xs.maxOf { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.maxOfOrNull { it * 2 }
private fun p04(): String =
    try {
        (xs.maxOfOrNull { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.maxOfWith(compareBy { it.length }) { it + it }
private fun p05(): String =
    try {
        (ws.maxOfWith(compareBy { it.length }) { it + it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.maxOfWithOrNull(reverseOrder()) { it }
private fun p06(): String =
    try {
        (ws.maxOfWithOrNull(reverseOrder()) { it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.maxOrNull()
private fun p07(): String =
    try {
        (xs.maxOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.maxWith(compareBy { it })
private fun p08(): String =
    try {
        (ws.maxWith(compareBy { it })).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.maxWithOrNull(reverseOrder())
private fun p09(): String =
    try {
        (ws.maxWithOrNull(reverseOrder())).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.min()
private fun p10(): String =
    try {
        (xs.min()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.minBy { -it }
private fun p11(): String =
    try {
        (xs.minBy { -it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.minByOrNull { -it }
private fun p12(): String =
    try {
        (xs.minByOrNull { -it }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
