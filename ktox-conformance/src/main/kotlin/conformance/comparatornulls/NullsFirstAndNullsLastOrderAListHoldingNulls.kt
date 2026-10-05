package conformance.comparatornulls.nullsfirstandnullslastorderalistholdingnulls

// nullsFirst and nullsLast order a list holding nulls - with no comparator, and with the comparator the rest are
// ordered by - each overload answering as Kotlin's: two functions of one name the standard library declares, which ktox
// writes in Kotlin for every target.
fun probe(): String {
    val withNulls = listOf(2, null, 1)
    return listOf(
        withNulls.sortedWith(nullsFirst()),
        withNulls.sortedWith(nullsLast()),
        withNulls.sortedWith(nullsFirst(reverseOrder())),
        withNulls.sortedWith(nullsLast(reverseOrder())),
    ).joinToString("|")
}
