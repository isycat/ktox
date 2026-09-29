package conformance.collectionsurface.g004emptylistintanytoassociatetomutablemapofz

private val xs = listOf(3, 1, 2)
private val ms get() = mutableListOf(3, 1, 2)
private val ws = listOf("b", "a", "c")

// emptyList<Int>().any()
private fun p01(): String =
    try {
        (emptyList<Int>().any()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.none { it > 5 }
private fun p02(): String =
    try {
        (xs.none { it > 5 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.none()
private fun p03(): String =
    try {
        (xs.none()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.asIterable().first()
private fun p04(): String =
    try {
        (xs.asIterable().first()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.asReversed()
private fun p05(): String =
    try {
        (xs.asReversed()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.asReversed().also { ms.add(9) }
private fun p06(): String =
    try {
        (ms.asReversed().also { ms.add(9) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.asSequence().map { it + 1 }.toList()
private fun p07(): String =
    try {
        (xs.asSequence().map { it + 1 }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.associate { it to it.length }
private fun p08(): String =
    try {
        (ws.associate { it to it.length }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.associateBy { it.uppercase() }
private fun p09(): String =
    try {
        (ws.associateBy { it.uppercase() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.associateBy({ it.uppercase() }, { it + it })
private fun p10(): String =
    try {
        (ws.associateBy({ it.uppercase() }, { it + it })).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.associateWith { it.length }
private fun p11(): String =
    try {
        (ws.associateWith { it.length }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.associateTo(mutableMapOf("z" to 0)) { it to 1 }
private fun p12(): String =
    try {
        (ws.associateTo(mutableMapOf("z" to 0)) { it to 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
