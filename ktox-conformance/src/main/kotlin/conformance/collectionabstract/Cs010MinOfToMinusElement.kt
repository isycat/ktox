package conformance.collectionabstract.cs010minoftominuselement

private val xs: Collection<Int> = setOf(3, 1, 2)
private val ws: Collection<String> = setOf("b", "a", "c")

// xs.minOf { it * 2 }
private fun p01(): String =
    try {
        (xs.minOf { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.minOfOrNull { it * 2 }
private fun p02(): String =
    try {
        (xs.minOfOrNull { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.minOfWith(reverseOrder()) { it }
private fun p03(): String =
    try {
        (ws.minOfWith(reverseOrder()) { it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.minOfWithOrNull(compareBy { it }) { it }
private fun p04(): String =
    try {
        (ws.minOfWithOrNull(compareBy { it }) { it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.minOrNull()
private fun p05(): String =
    try {
        (xs.minOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.minWith(reverseOrder())
private fun p06(): String =
    try {
        (ws.minWith(reverseOrder())).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.minWithOrNull(compareBy { it })
private fun p07(): String =
    try {
        (ws.minWithOrNull(compareBy { it })).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.minus(1)
private fun p08(): String =
    try {
        (xs.minus(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs - 3
private fun p09(): String =
    try {
        (xs - 3).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.minus(listOf(1, 2))
private fun p10(): String =
    try {
        (xs.minus(listOf(1, 2))).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs - setOf(3)
private fun p11(): String =
    try {
        (xs - setOf(3)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.minusElement(2)
private fun p12(): String =
    try {
        (xs.minusElement(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
