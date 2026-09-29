package conformance.collectionsurface.g053nstostringtosetofnotnullnull

private val ns = listOf(1, null, 3)

// ns.toString()
private fun p01(): String =
    try {
        (ns.toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(1.0, 2.5).toString()
private fun p02(): String =
    try {
        (listOf(1.0, 2.5).toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf("a", "b").toString()
private fun p03(): String =
    try {
        (listOf("a", "b").toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf('a', 'b').toString()
private fun p04(): String =
    try {
        (listOf('a', 'b').toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(true, null).toString()
private fun p05(): String =
    try {
        (listOf(true, null).toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(listOf(1), listOf(2, 3)).toString()
private fun p06(): String =
    try {
        (listOf(listOf(1), listOf(2, 3)).toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// mapOf(1 to listOf("a"), 2 to emptyList()).toString()
private fun p07(): String =
    try {
        (mapOf(1 to listOf("a"), 2 to emptyList()).toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(1 to 2).toString()
private fun p08(): String =
    try {
        (listOf(1 to 2).toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// emptyMap<String, Int>().toString()
private fun p09(): String =
    try {
        (emptyMap<String, Int>().toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOfNotNull(1, null, 3)
private fun p10(): String =
    try {
        (listOfNotNull(1, null, 3)).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOfNotNull(null as Int?)
private fun p11(): String =
    try {
        (listOfNotNull(null as Int?)).toString()
    } catch (e: Exception) {
        "threw"
    }

// setOfNotNull(1, null, 1)
private fun p12(): String =
    try {
        (setOfNotNull(1, null, 1)).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
