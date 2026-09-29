package conformance.collectionsurface.g024mgettomsize

private val m = mapOf("a" to 1, "b" to 2)
private val mm get() = mutableMapOf("a" to 1, "b" to 2)

// m.get("b")
private fun p01(): String =
    try {
        (m.get("b")).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.getValue("a")
private fun p02(): String =
    try {
        (m.getValue("a")).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.getOrDefault("z", 7)
private fun p03(): String =
    try {
        (m.getOrDefault("z", 7)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.getOrElse("z") { 9 }
private fun p04(): String =
    try {
        (m.getOrElse("z") { 9 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.getOrPut("z") { 5 } + mm.size
private fun p05(): String =
    try {
        (mm.getOrPut("z") { 5 } + mm.size).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.containsKey("a")
private fun p06(): String =
    try {
        (m.containsKey("a")).toString()
    } catch (e: Exception) {
        "threw"
    }

// "z" in m
private fun p07(): String =
    try {
        ("z" in m).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.containsValue(2)
private fun p08(): String =
    try {
        (m.containsValue(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.keys
private fun p09(): String =
    try {
        (m.keys).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.values
private fun p10(): String =
    try {
        (m.values).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.entries.map { it.key + it.value }
private fun p11(): String =
    try {
        (m.entries.map { it.key + it.value }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.size
private fun p12(): String =
    try {
        (m.size).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
