package conformance.smartcasts.anullablearrayisreadafteritsnullcheck

// A nullable array - a parameter, an extension's receiver - read after the check that it is there: its members (size,
// get, iteration) answer as on any array. Kotlin smart-casts it; a target holding a nullable in its own shape takes the
// value out at every such read.
fun count(items: Array<out Int>?): Int {
    if (items == null) return -1
    return items.size
}

fun Array<out Int>?.total(): Int {
    if (this == null) return 0
    var sum = 0
    for (item in this) sum += item
    return sum + size
}

fun Array<out Int>?.sameAs(other: Array<out Int>?): Boolean {
    if (this === other) return true
    if (this == null || other == null) return false
    if (size != other.size) return false
    var index = 0
    while (index < size) {
        if (get(index) != other.get(index)) return false
        index += 1
    }
    return true
}

fun firstOf(items: IntArray?): Int = if (items == null || items.isEmpty()) -1 else items[0]

fun probe(): String {
    val none: Array<out Int>? = null
    return listOf(
        count(arrayOf(1, 2, 3)),
        count(none),
        arrayOf(1, 2).total(),
        none.total(),
        arrayOf(1, 2).sameAs(arrayOf(1, 2)),
        arrayOf(1, 2).sameAs(arrayOf(2, 1)),
        none.sameAs(none),
        arrayOf(1).sameAs(none),
        firstOf(intArrayOf(7, 8)),
        firstOf(null),
        firstOf(intArrayOf()),
    ).joinToString(" ")
}
