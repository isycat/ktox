package conformance.mapkeysfromone.g002inmtomcountvalue

private val m = mapOf(1 to 10, 2 to 20)

// 2 !in m
private fun p01(): String =
    try {
        (2 !in m).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.contains(2)
private fun p02(): String =
    try {
        (m.contains(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.containsValue(20)
private fun p03(): String =
    try {
        (m.containsValue(20)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.containsValue(2)
private fun p04(): String =
    try {
        (m.containsValue(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.keys
private fun p05(): String =
    try {
        (m.keys).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.values
private fun p06(): String =
    try {
        (m.values).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.entries.map { it.key + it.value }
private fun p07(): String =
    try {
        (m.entries.map { it.key + it.value }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.size
private fun p08(): String =
    try {
        (m.size).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.isEmpty()
private fun p09(): String =
    try {
        (m.isEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.isNotEmpty()
private fun p10(): String =
    try {
        (m.isNotEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.count()
private fun p11(): String =
    try {
        (m.count()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.count { it.value > 10 }
private fun p12(): String =
    try {
        (m.count { it.value > 10 }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
