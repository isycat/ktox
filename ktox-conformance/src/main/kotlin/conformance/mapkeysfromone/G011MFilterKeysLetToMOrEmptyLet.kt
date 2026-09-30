package conformance.mapkeysfromone.g011mfilterkeyslettomoremptylet

private val m = mapOf(1 to 10, 2 to 20)

// m.filterKeys { it > 1 }.let { "" + (2 in it) + (20 in it) + (it - 2) }
private fun p01(): String =
    try {
        (m.filterKeys { it > 1 }.let { "" + (2 in it) + (20 in it) + (it - 2) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.filterValues { it > 10 }.let { "" + (2 in it) + (1 in it) + (it - 2) }
private fun p02(): String =
    try {
        (m.filterValues { it > 10 }.let { "" + (2 in it) + (1 in it) + (it - 2) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.filter { it.key > 0 }.let { "" + (1 in it) + (10 in it) + (it - 1) }
private fun p03(): String =
    try {
        (m.filter { it.key > 0 }.let { "" + (1 in it) + (10 in it) + (it - 1) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.filterNot { it.key > 1 }.let { "" + (1 in it) + (10 in it) + (it - 1) }
private fun p04(): String =
    try {
        (m.filterNot { it.key > 1 }.let { "" + (1 in it) + (10 in it) + (it - 1) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.mapValues { it.value + 1 }.let { "" + (1 in it) + (11 in it) + (it - 1) }
private fun p05(): String =
    try {
        (m.mapValues { it.value + 1 }.let { "" + (1 in it) + (11 in it) + (it - 1) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.mapKeys { it.key + 1 }.let { "" + (2 in it) + (3 in it) + (1 in it) + (it - 2) }
private fun p06(): String =
    try {
        (m.mapKeys { it.key + 1 }.let { "" + (2 in it) + (3 in it) + (1 in it) + (it - 2) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// (m + (3 to 30)).let { "" + (3 in it) + (30 in it) + (it - 3) }
private fun p07(): String =
    try {
        ((m + (3 to 30)).let { "" + (3 in it) + (30 in it) + (it - 3) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// (m + mapOf(3 to 30)).let { "" + (3 in it) + (30 in it) + (it - 3) }
private fun p08(): String =
    try {
        ((m + mapOf(3 to 30)).let { "" + (3 in it) + (30 in it) + (it - 3) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// (m + listOf(3 to 30)).let { "" + (3 in it) + (30 in it) + (it - 3) }
private fun p09(): String =
    try {
        ((m + listOf(3 to 30)).let { "" + (3 in it) + (30 in it) + (it - 3) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// (m - 1).let { "" + (1 in it) + (2 in it) + (20 in it) + (it - 2) }
private fun p10(): String =
    try {
        ((m - 1).let { "" + (1 in it) + (2 in it) + (20 in it) + (it - 2) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// (m - listOf(1)).let { "" + (1 in it) + (2 in it) + (20 in it) + (it - 2) }
private fun p11(): String =
    try {
        ((m - listOf(1)).let { "" + (1 in it) + (2 in it) + (20 in it) + (it - 2) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.orEmpty().let { "" + (1 in it) + (10 in it) + (it - 1) }
private fun p12(): String =
    try {
        (m.orEmpty().let { "" + (1 in it) + (10 in it) + (it - 1) }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
