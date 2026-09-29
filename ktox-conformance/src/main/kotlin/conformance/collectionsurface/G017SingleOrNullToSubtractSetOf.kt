package conformance.collectionsurface.g017singleornulltosubtractsetof

private val xs = listOf(3, 1, 2)
private val ws = listOf("b", "a", "c")

// xs.singleOrNull()
private fun p01(): String =
    try {
        (xs.singleOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.singleOrNull { it > 1 }
private fun p02(): String =
    try {
        (xs.singleOrNull { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.slice(0..1)
private fun p03(): String =
    try {
        (xs.slice(0..1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.slice(listOf(2, 0))
private fun p04(): String =
    try {
        (xs.slice(listOf(2, 0))).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.sorted()
private fun p05(): String =
    try {
        (xs.sorted()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.sortedBy { it }
private fun p06(): String =
    try {
        (ws.sortedBy { it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.sortedByDescending { it }
private fun p07(): String =
    try {
        (xs.sortedByDescending { it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.sortedDescending()
private fun p08(): String =
    try {
        (xs.sortedDescending()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.sortedWith(compareBy { -it })
private fun p09(): String =
    try {
        (xs.sortedWith(compareBy { -it })).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.sortedWith(compareBy<String> { it.length }.thenByDescending { it })
private fun p10(): String =
    try {
        (ws.sortedWith(compareBy<String> { it.length }.thenByDescending { it })).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.subList(1, 3)
private fun p11(): String =
    try {
        (xs.subList(1, 3)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.subtract(setOf(1))
private fun p12(): String =
    try {
        (xs.subtract(setOf(1))).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
