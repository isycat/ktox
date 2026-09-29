package conformance.collectionsurface.g019listoflltowindowed

private val xs = listOf(3, 1, 2)
private val ps = listOf("a" to 1, "b" to 2)

// listOf(1L, 2L).toLongArray().toList()
private fun p01(): String =
    try {
        (listOf(1L, 2L).toLongArray().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toHashSet().size
private fun p02(): String =
    try {
        (xs.toHashSet().size).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toList()
private fun p03(): String =
    try {
        (xs.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ps.toMap()
private fun p04(): String =
    try {
        (ps.toMap()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ps.toMap(mutableMapOf("z" to 9))
private fun p05(): String =
    try {
        (ps.toMap(mutableMapOf("z" to 9))).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toMutableList().also { it.add(0) }
private fun p06(): String =
    try {
        (xs.toMutableList().also { it.add(0) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toMutableSet().also { it.add(1) }.size
private fun p07(): String =
    try {
        (xs.toMutableSet().also { it.add(1) }.size).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toSet()
private fun p08(): String =
    try {
        (xs.toSet()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toTypedArray().toList()
private fun p09(): String =
    try {
        (xs.toTypedArray().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.union(listOf(3, 4))
private fun p10(): String =
    try {
        (xs.union(listOf(3, 4))).toString()
    } catch (e: Exception) {
        "threw"
    }

// ps.unzip()
private fun p11(): String =
    try {
        (ps.unzip()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.windowed(2)
private fun p12(): String =
    try {
        (xs.windowed(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
