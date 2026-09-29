package conformance.collectionabstract.ms050applycleartoapplythisthis

private val ms: MutableCollection<Int> get() = mutableSetOf(3, 1, 2)

// ms.apply { clear() }
private fun p01(): String =
    try {
        (ms.apply { clear() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { this += 4; this += listOf(5); this -= 3 }
private fun p02(): String =
    try {
        (ms.apply { this += 4; this += listOf(5); this -= 3 }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02()).joinToString("\n")
