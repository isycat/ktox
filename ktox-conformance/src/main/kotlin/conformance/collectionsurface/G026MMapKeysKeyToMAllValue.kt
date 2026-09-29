package conformance.collectionsurface.g026mmapkeyskeytomallvalue

private val m = mapOf("a" to 1, "b" to 2)

// m.mapKeys { it.key.uppercase() }
private fun p01(): String =
    try {
        (m.mapKeys { it.key.uppercase() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.mapValues { it.value * 10 }
private fun p02(): String =
    try {
        (m.mapValues { it.value * 10 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.mapValues { (k, v) -> k + v }
private fun p03(): String =
    try {
        (m.mapValues { (k, v) -> k + v }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.mapKeysTo(mutableMapOf<String, Int>()) { it.key + "!" }
private fun p04(): String =
    try {
        (m.mapKeysTo(mutableMapOf<String, Int>()) { it.key + "!" }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.mapValuesTo(mutableMapOf<String, String>()) { "v" + it.value }
private fun p05(): String =
    try {
        (m.mapValuesTo(mutableMapOf<String, String>()) { "v" + it.value }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.mapNotNull { it.value.takeIf { v -> v > 1 } }
private fun p06(): String =
    try {
        (m.mapNotNull { it.value.takeIf { v -> v > 1 } }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.flatMap { listOf(it.key, it.key) }
private fun p07(): String =
    try {
        (m.flatMap { listOf(it.key, it.key) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { var t = ""; m.forEach { t += it.key + it.value }; t }
private fun p08(): String =
    try {
        (run { var t = ""; m.forEach { t += it.key + it.value }; t }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { var t = ""; m.forEach { (k, v) -> t += k + v }; t }
private fun p09(): String =
    try {
        (run { var t = ""; m.forEach { (k, v) -> t += k + v }; t }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { var t = ""; for ((k, v) in m) t += k + v; t }
private fun p10(): String =
    try {
        (run { var t = ""; for ((k, v) in m) t += k + v; t }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.any { it.value > 1 }
private fun p11(): String =
    try {
        (m.any { it.value > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.all { it.value > 1 }
private fun p12(): String =
    try {
        (m.all { it.value > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
