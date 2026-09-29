package conformance.collectionsurface.g054mutablelistofintisemptytonullslastintcompare

// mutableListOf<Int>().isEmpty()
private fun p01(): String =
    try {
        (mutableListOf<Int>().isEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

// emptyList<Int>().size
private fun p02(): String =
    try {
        (emptyList<Int>().size).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(1).singleOrNull()
private fun p03(): String =
    try {
        (listOf(1).singleOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }

// compareBy<String> { it.length }.thenBy { it }.compare("ab", "b")
private fun p04(): String =
    try {
        (compareBy<String> { it.length }.thenBy { it }.compare("ab", "b")).toString()
    } catch (e: Exception) {
        "threw"
    }

// compareByDescending<Int> { it }.compare(1, 2)
private fun p05(): String =
    try {
        (compareByDescending<Int> { it }.compare(1, 2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// naturalOrder<Int>().compare(1, 2)
private fun p06(): String =
    try {
        (naturalOrder<Int>().compare(1, 2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// reverseOrder<Int>().compare(1, 2)
private fun p07(): String =
    try {
        (reverseOrder<Int>().compare(1, 2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// compareValues(1, 2)
private fun p08(): String =
    try {
        (compareValues(1, 2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// compareValues(null, 1)
private fun p09(): String =
    try {
        (compareValues(null, 1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// compareValuesBy("a", "bb") { it.length }
private fun p10(): String =
    try {
        (compareValuesBy("a", "bb") { it.length }).toString()
    } catch (e: Exception) {
        "threw"
    }

// nullsFirst<Int>().compare(null, 1)
private fun p11(): String =
    try {
        (nullsFirst<Int>().compare(null, 1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// nullsLast<Int>().compare(null, 1)
private fun p12(): String =
    try {
        (nullsLast<Int>().compare(null, 1)).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
