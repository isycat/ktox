package conformance.mapkeysfromone.g003mfiltervaluetommapkeystomutablemapof

private val m = mapOf(1 to 10, 2 to 20)

// m.filter { it.value > 10 }
private fun p01(): String =
    try {
        (m.filter { it.value > 10 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.filter { (k, v) -> k == 1 && v == 10 }
private fun p02(): String =
    try {
        (m.filter { (k, v) -> k == 1 && v == 10 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.filterKeys { it > 1 }
private fun p03(): String =
    try {
        (m.filterKeys { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.filterValues { it < 20 }
private fun p04(): String =
    try {
        (m.filterValues { it < 20 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.filterNot { it.key == 1 }
private fun p05(): String =
    try {
        (m.filterNot { it.key == 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.filterTo(mutableMapOf(9 to 0)) { it.value > 10 }
private fun p06(): String =
    try {
        (m.filterTo(mutableMapOf(9 to 0)) { it.value > 10 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.map { it.key + it.value }
private fun p07(): String =
    try {
        (m.map { it.key + it.value }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.map { (k, v) -> k * v }
private fun p08(): String =
    try {
        (m.map { (k, v) -> k * v }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.mapKeys { it.key + 100 }
private fun p09(): String =
    try {
        (m.mapKeys { it.key + 100 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.mapValues { it.value * 10 }
private fun p10(): String =
    try {
        (m.mapValues { it.value * 10 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.mapValues { (k, v) -> k + v }
private fun p11(): String =
    try {
        (m.mapValues { (k, v) -> k + v }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.mapKeysTo(mutableMapOf<Int, Int>()) { it.key + 10 }
private fun p12(): String =
    try {
        (m.mapKeysTo(mutableMapOf<Int, Int>()) { it.key + 10 }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
