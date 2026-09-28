package conformance.collectionedgeops.singleanswerstheonlyelementandthrowstwodifferentways

fun singleOf(items: List<Int>): String {
    try {
        return "" + items.single()
    } catch (e: NoSuchElementException) {
        return "nsee"
    } catch (e: IllegalArgumentException) {
        return "iae"
    }
}

fun singleOver(items: List<Int>): String {
    try {
        return "" + items.single { it > 1 }
    } catch (e: NoSuchElementException) {
        return "nsee"
    } catch (e: IllegalArgumentException) {
        return "iae"
    }
}

fun probe(): String =
    singleOf(listOf(7)) + "|" + singleOf(listOf()) + "|" + singleOf(listOf(1, 2)) + "|" +
        listOf(7).singleOrNull() + "|" + listOf<Int>().singleOrNull() + "|" + listOf(1, 2).singleOrNull() + "|" +
        singleOver(listOf(1, 2)) + "|" + singleOver(listOf(1)) + "|" + singleOver(listOf(2, 3)) + "|" +
        listOf(1, 2).singleOrNull { it > 1 } + "|" + listOf(2, 3).singleOrNull { it > 1 }
