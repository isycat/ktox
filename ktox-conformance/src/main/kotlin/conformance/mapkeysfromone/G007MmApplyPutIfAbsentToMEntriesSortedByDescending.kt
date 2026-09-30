package conformance.mapkeysfromone.g007mmapplyputifabsenttomentriessortedbydescending

private val mm get() = mutableMapOf(1 to 10, 2 to 20)
private val m = mapOf(1 to 10, 2 to 20)

// mm.apply { putIfAbsent(7, 70) }
private fun p01(): String =
    try {
        (mm.apply { putIfAbsent(7, 70) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.remove(1)
private fun p02(): String =
    try {
        (mm.remove(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.remove(10)
private fun p03(): String =
    try {
        (mm.remove(10)).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.remove(99)
private fun p04(): String =
    try {
        (mm.remove(99)).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { remove(1) }
private fun p05(): String =
    try {
        (mm.apply { remove(1) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.apply { clear() }
private fun p06(): String =
    try {
        (mm.apply { clear() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.maxBy { it.value }.key
private fun p07(): String =
    try {
        (m.maxBy { it.value }.key).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.minByOrNull { it.value }?.key
private fun p08(): String =
    try {
        (m.minByOrNull { it.value }?.key).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.maxOf { it.value }
private fun p09(): String =
    try {
        (m.maxOf { it.value }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.entries.first().toPair()
private fun p10(): String =
    try {
        (m.entries.first().toPair()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.entries.sumOf { it.value }
private fun p11(): String =
    try {
        (m.entries.sumOf { it.value }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.entries.sortedByDescending { it.value }.map { it.key }
private fun p12(): String =
    try {
        (m.entries.sortedByDescending { it.value }.map { it.key }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
