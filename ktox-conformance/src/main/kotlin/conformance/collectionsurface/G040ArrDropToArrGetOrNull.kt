package conformance.collectionsurface.g040arrdroptoarrgetornull

private val arr get() = arrayOf(3, 1, 2)

// arr.drop(1)
private fun p01(): String =
    try {
        (arr.drop(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.slice(1..2)
private fun p02(): String =
    try {
        (arr.slice(1..2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { var t = 0; for (x in arr) t += x; t }
private fun p03(): String =
    try {
        (run { var t = 0; for (x in arr) t += x; t }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { var t = 0; for (i in arr.indices) t += i * arr[i]; t }
private fun p04(): String =
    try {
        (run { var t = 0; for (i in arr.indices) t += i * arr[i]; t }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { var t = 0; for ((i, x) in arr.withIndex()) t += i * x; t }
private fun p05(): String =
    try {
        (run { var t = 0; for ((i, x) in arr.withIndex()) t += i * x; t }).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.zip(arrayOf("a", "b"))
private fun p06(): String =
    try {
        (arr.zip(arrayOf("a", "b"))).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.fold(0) { a, x -> a + x }
private fun p07(): String =
    try {
        (arr.fold(0) { a, x -> a + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.reduce { a, x -> a * x }
private fun p08(): String =
    try {
        (arr.reduce { a, x -> a * x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.distinct()
private fun p09(): String =
    try {
        (arr.distinct()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.groupBy { it % 2 }
private fun p10(): String =
    try {
        (arr.groupBy { it % 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.associateWith { it + 1 }
private fun p11(): String =
    try {
        (arr.associateWith { it + 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.getOrNull(9)
private fun p12(): String =
    try {
        (arr.getOrNull(9)).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
