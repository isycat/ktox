package conformance.mapkeysfromone.g004mmapvaluestomutablemapoftomtolist

private val m = mapOf(1 to 10, 2 to 20)

// m.mapValuesTo(mutableMapOf<Int, String>()) { "v" + it.value }
private fun p01(): String =
    try {
        (m.mapValuesTo(mutableMapOf<Int, String>()) { "v" + it.value }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.mapNotNull { it.value.takeIf { v -> v > 10 } }
private fun p02(): String =
    try {
        (m.mapNotNull { it.value.takeIf { v -> v > 10 } }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.flatMap { listOf(it.key, it.key) }
private fun p03(): String =
    try {
        (m.flatMap { listOf(it.key, it.key) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { var t = ""; m.forEach { t += it.key + it.value }; t }
private fun p04(): String =
    try {
        (run { var t = ""; m.forEach { t += it.key + it.value }; t }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { var t = ""; m.forEach { (k, v) -> t += k + v }; t }
private fun p05(): String =
    try {
        (run { var t = ""; m.forEach { (k, v) -> t += k + v }; t }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { var t = ""; for ((k, v) in m) t += k + v; t }
private fun p06(): String =
    try {
        (run { var t = ""; for ((k, v) in m) t += k + v; t }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { var t = ""; for (e in m) t += e.key + e.value; t }
private fun p07(): String =
    try {
        (run { var t = ""; for (e in m) t += e.key + e.value; t }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.any { it.value > 10 }
private fun p08(): String =
    try {
        (m.any { it.value > 10 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.all { it.value > 10 }
private fun p09(): String =
    try {
        (m.all { it.value > 10 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.none { it.value > 50 }
private fun p10(): String =
    try {
        (m.none { it.value > 50 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.any()
private fun p11(): String =
    try {
        (m.any()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.toList()
private fun p12(): String =
    try {
        (m.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
