package conformance.collectioninterfaces.alistisreadandwrittenwhateveritis

fun <T> ends(items: List<T>): String = "" + items[0] + items.get(items.size - 1) + items.indexOf(items[0]) + items.lastIndex + items.indices

fun <T> swap(items: MutableList<T>, i: Int, j: Int): MutableList<T> {
    val held = items[i]
    items[i] = items[j]
    items.set(j, held)
    return items
}

fun <T> edit(items: MutableList<T>, item: T): String {
    items.add(0, item)
    val removed = items.removeAt(items.size - 1)
    return "" + removed + items + items.subList(0, 1)
}

fun probe(): String =
    ends(listOf(1, 2, 3)) + ends(mutableListOf("a")) + ends(arrayListOf(1.5, 2.5)) + swap(mutableListOf(1, 2, 3), 0, 2) +
        edit(mutableListOf("a", "b"), "z") + edit(arrayListOf(1), 2)
