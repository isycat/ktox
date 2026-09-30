package conformance.mapkeysfromone.g008mkeyssortedtomiteratornext

private val m = mapOf(1 to 10, 2 to 20)

// m.keys.sorted()
private fun p01(): String =
    try {
        (m.keys.sorted()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.keys.sum()
private fun p02(): String =
    try {
        (m.keys.sum()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.keys.contains(2)
private fun p03(): String =
    try {
        (m.keys.contains(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// 2 in m.keys
private fun p04(): String =
    try {
        (2 in m.keys).toString()
    } catch (e: Exception) {
        "threw"
    }

// 20 in m.keys
private fun p05(): String =
    try {
        (20 in m.keys).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.values.sum()
private fun p06(): String =
    try {
        (m.values.sum()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.values.contains(20)
private fun p07(): String =
    try {
        (m.values.contains(20)).toString()
    } catch (e: Exception) {
        "threw"
    }

// 2 in m.values
private fun p08(): String =
    try {
        (2 in m.values).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.onEach { it.value + 1 }
private fun p09(): String =
    try {
        (m.onEach { it.value + 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.firstNotNullOfOrNull { it.key.takeIf { k -> k > 1 } }
private fun p10(): String =
    try {
        (m.firstNotNullOfOrNull { it.key.takeIf { k -> k > 1 } }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.asSequence().map { it.key }.toList()
private fun p11(): String =
    try {
        (m.asSequence().map { it.key }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { val it = m.iterator(); val e = it.next(); "" + e.key + e.value + it.hasNext() }
private fun p12(): String =
    try {
        (run { val it = m.iterator(); val e = it.next(); "" + e.key + e.value + it.hasNext() }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
