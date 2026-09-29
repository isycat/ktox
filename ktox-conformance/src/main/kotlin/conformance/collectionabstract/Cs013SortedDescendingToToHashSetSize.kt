package conformance.collectionabstract.cs013sorteddescendingtotohashsetsize

private val xs: Collection<Int> = setOf(3, 1, 2)
private val ws: Collection<String> = setOf("b", "a", "c")

// xs.sortedDescending()
private fun p01(): String =
    try {
        (xs.sortedDescending()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.sortedWith(compareBy { -it })
private fun p02(): String =
    try {
        (xs.sortedWith(compareBy { -it })).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.sortedWith(compareBy<String> { it.length }.thenByDescending { it })
private fun p03(): String =
    try {
        (ws.sortedWith(compareBy<String> { it.length }.thenByDescending { it })).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.subtract(setOf(1))
private fun p04(): String =
    try {
        (xs.subtract(setOf(1))).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.sum()
private fun p05(): String =
    try {
        (xs.sum()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.sumOf { it * 2 }
private fun p06(): String =
    try {
        (xs.sumOf { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.sumOf { it * 1.5 }
private fun p07(): String =
    try {
        (xs.sumOf { it * 1.5 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.take(2)
private fun p08(): String =
    try {
        (xs.take(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.take(0)
private fun p09(): String =
    try {
        (xs.take(0)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.takeWhile { it > 2 }
private fun p10(): String =
    try {
        (xs.takeWhile { it > 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toIntArray().toList()
private fun p11(): String =
    try {
        (xs.toIntArray().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toHashSet().size
private fun p12(): String =
    try {
        (xs.toHashSet().size).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
