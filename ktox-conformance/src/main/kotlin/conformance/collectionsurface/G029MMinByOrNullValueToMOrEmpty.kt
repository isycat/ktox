package conformance.collectionsurface.g029mminbyornullvaluetomorempty

private val m = mapOf("a" to 1, "b" to 2)

// m.minByOrNull { it.value }?.key
private fun p01(): String =
    try {
        (m.minByOrNull { it.value }?.key).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.maxOf { it.value }
private fun p02(): String =
    try {
        (m.maxOf { it.value }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.entries.first().toPair()
private fun p03(): String =
    try {
        (m.entries.first().toPair()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.entries.sumOf { it.value }
private fun p04(): String =
    try {
        (m.entries.sumOf { it.value }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.entries.sortedByDescending { it.value }.map { it.key }
private fun p05(): String =
    try {
        (m.entries.sortedByDescending { it.value }.map { it.key }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.keys.sorted()
private fun p06(): String =
    try {
        (m.keys.sorted()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.values.sum()
private fun p07(): String =
    try {
        (m.values.sum()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.onEach { it.value + 1 }
private fun p08(): String =
    try {
        (m.onEach { it.value + 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.firstNotNullOfOrNull { it.key.takeIf { k -> k > "a" } }
private fun p09(): String =
    try {
        (m.firstNotNullOfOrNull { it.key.takeIf { k -> k > "a" } }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.asSequence().map { it.key }.toList()
private fun p10(): String =
    try {
        (m.asSequence().map { it.key }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { val it = m.iterator(); val e = it.next(); e.key + e.value + it.hasNext() }
private fun p11(): String =
    try {
        (run { val it = m.iterator(); val e = it.next(); e.key + e.value + it.hasNext() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.orEmpty()
private fun p12(): String =
    try {
        (m.orEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
