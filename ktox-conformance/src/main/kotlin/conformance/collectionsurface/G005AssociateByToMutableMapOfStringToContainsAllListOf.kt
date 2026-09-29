package conformance.collectionsurface.g005associatebytomutablemapofstringtocontainsalllistof

private val ws = listOf("b", "a", "c")
private val xs = listOf(3, 1, 2)

// ws.associateByTo(mutableMapOf<String, String>()) { it + "!" }
private fun p01(): String =
    try {
        (ws.associateByTo(mutableMapOf<String, String>()) { it + "!" }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.associateWithTo(mutableMapOf<String, Int>()) { it.length }
private fun p02(): String =
    try {
        (ws.associateWithTo(mutableMapOf<String, Int>()) { it.length }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.average()
private fun p03(): String =
    try {
        (xs.average()).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(1.5, 2.5).average()
private fun p04(): String =
    try {
        (listOf(1.5, 2.5).average()).toString()
    } catch (e: Exception) {
        "threw"
    }

// emptyList<Int>().average().isNaN()
private fun p05(): String =
    try {
        (emptyList<Int>().average().isNaN()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.chunked(2)
private fun p06(): String =
    try {
        (xs.chunked(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.chunked(2) { it.sum() }
private fun p07(): String =
    try {
        (xs.chunked(2) { it.sum() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.component1() + xs.component2() + xs.component3()
private fun p08(): String =
    try {
        (xs.component1() + xs.component2() + xs.component3()).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(1, 2, 3, 4, 5).let { (a, b, c, d, e) -> a + b * c - d + e }
private fun p09(): String =
    try {
        (listOf(1, 2, 3, 4, 5).let { (a, b, c, d, e) -> a + b * c - d + e }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.contains(2)
private fun p10(): String =
    try {
        (xs.contains(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// 2 in xs
private fun p11(): String =
    try {
        (2 in xs).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.containsAll(listOf(1, 3))
private fun p12(): String =
    try {
        (xs.containsAll(listOf(1, 3))).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
