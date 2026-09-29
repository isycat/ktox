package conformance.collectionsurface.g025misemptytommaprepeat

private val m = mapOf("a" to 1, "b" to 2)

// m.isEmpty()
private fun p01(): String =
    try {
        (m.isEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.isNotEmpty()
private fun p02(): String =
    try {
        (m.isNotEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.count()
private fun p03(): String =
    try {
        (m.count()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.count { it.value > 1 }
private fun p04(): String =
    try {
        (m.count { it.value > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.filter { it.value > 1 }
private fun p05(): String =
    try {
        (m.filter { it.value > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.filter { (k, v) -> k == "a" && v == 1 }
private fun p06(): String =
    try {
        (m.filter { (k, v) -> k == "a" && v == 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.filterKeys { it > "a" }
private fun p07(): String =
    try {
        (m.filterKeys { it > "a" }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.filterValues { it < 2 }
private fun p08(): String =
    try {
        (m.filterValues { it < 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.filterNot { it.key == "a" }
private fun p09(): String =
    try {
        (m.filterNot { it.key == "a" }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.filterTo(mutableMapOf("z" to 0)) { it.value > 1 }
private fun p10(): String =
    try {
        (m.filterTo(mutableMapOf("z" to 0)) { it.value > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.map { it.key + it.value }
private fun p11(): String =
    try {
        (m.map { it.key + it.value }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.map { (k, v) -> k.repeat(v) }
private fun p12(): String =
    try {
        (m.map { (k, v) -> k.repeat(v) }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
