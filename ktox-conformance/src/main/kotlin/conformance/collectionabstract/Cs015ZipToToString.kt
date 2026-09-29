package conformance.collectionabstract.cs015ziptotostring

private val xs: Collection<Int> = setOf(3, 1, 2)
private val ws: Collection<String> = setOf("b", "a", "c")

// xs.zip(ws) { a, b -> b + a }
private fun p01(): String =
    try {
        (xs.zip(ws) { a, b -> b + a }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.zipWithNext()
private fun p02(): String =
    try {
        (xs.zipWithNext()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.zipWithNext { a, b -> a - b }
private fun p03(): String =
    try {
        (xs.zipWithNext { a, b -> a - b }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.shuffled().sorted()
private fun p04(): String =
    try {
        (xs.shuffled().sorted()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.random() in xs
private fun p05(): String =
    try {
        (xs.random() in xs).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.randomOrNull() != null
private fun p06(): String =
    try {
        (xs.randomOrNull() != null).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.asSequence().filter { it > 1 }.map { it * 2 }.sorted().toList()
private fun p07(): String =
    try {
        (xs.asSequence().filter { it > 1 }.map { it * 2 }.sorted().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.asSequence().flatMap { it.asSequence() }.joinToString("")
private fun p08(): String =
    try {
        (ws.asSequence().flatMap { it.asSequence() }.joinToString("")).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs == listOf(3, 1, 2)
private fun p09(): String =
    try {
        (xs == listOf(3, 1, 2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs == listOf(1, 2, 3)
private fun p10(): String =
    try {
        (xs == listOf(1, 2, 3)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.hashCode() == listOf(3, 1, 2).hashCode()
private fun p11(): String =
    try {
        (xs.hashCode() == listOf(3, 1, 2).hashCode()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toString()
private fun p12(): String =
    try {
        (xs.toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
