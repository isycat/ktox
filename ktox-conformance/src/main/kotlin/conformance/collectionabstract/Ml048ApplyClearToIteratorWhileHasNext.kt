package conformance.collectionabstract.ml048applycleartoiteratorwhilehasnext

private val ms: MutableCollection<Int> get() = mutableListOf(3, 1, 2)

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

// run { val it = ms.iterator(); while (it.hasNext()) if (it.next() == 1) it.remove(); ms }
private fun p03(): String =
    try {
        (run { val it = ms.iterator(); while (it.hasNext()) if (it.next() == 1) it.remove(); ms }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03()).joinToString("\n")
