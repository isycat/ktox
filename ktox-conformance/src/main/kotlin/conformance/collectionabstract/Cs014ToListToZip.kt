package conformance.collectionabstract.cs014tolisttozip

private val xs: Collection<Int> = setOf(3, 1, 2)
private val ws: Collection<String> = setOf("b", "a", "c")

// xs.toList()
private fun p01(): String =
    try {
        (xs.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toMutableList().also { it.add(0) }
private fun p02(): String =
    try {
        (xs.toMutableList().also { it.add(0) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toMutableSet().also { it.add(1) }.size
private fun p03(): String =
    try {
        (xs.toMutableSet().also { it.add(1) }.size).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toSet()
private fun p04(): String =
    try {
        (xs.toSet()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toTypedArray().toList()
private fun p05(): String =
    try {
        (xs.toTypedArray().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.union(listOf(3, 4))
private fun p06(): String =
    try {
        (xs.union(listOf(3, 4))).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.windowed(2)
private fun p07(): String =
    try {
        (xs.windowed(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.windowed(2, 2, true)
private fun p08(): String =
    try {
        (xs.windowed(2, 2, true)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.windowed(2) { it.sum() }
private fun p09(): String =
    try {
        (xs.windowed(2) { it.sum() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.withIndex().map { it.index * it.value }
private fun p10(): String =
    try {
        (xs.withIndex().map { it.index * it.value }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.withIndex().toList()
private fun p11(): String =
    try {
        (xs.withIndex().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.zip(ws)
private fun p12(): String =
    try {
        (xs.zip(ws)).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
