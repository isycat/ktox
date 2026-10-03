package conformance.mutablecollections.amutablecollectionchangesthelistorsetitholds

// A MutableCollection a program's function is handed changes the list or the set it holds as that list or set: an
// add to a set keeps one of each, a remove takes the first equal element, and the caller sees the change.
fun <T> addEach(target: MutableCollection<T>, vararg items: T): Int {
    var added = 0
    for (item in items) if (target.add(item)) added++
    return added
}

fun <T> dropAll(target: MutableCollection<T>, items: Collection<T>): Boolean = target.removeAll(items)

fun describe(target: MutableCollection<String>): String {
    target.add("z")
    target.remove("a")
    return "${target.size} ${target.contains("z")} ${target.isEmpty()} $target"
}

fun probe(): String {
    val list = mutableListOf(1, 2)
    val set = mutableSetOf(1, 2)
    return listOf(
        "${addEach(list, 2, 3, 3)} $list",
        "${addEach(set, 2, 3, 3)} $set",
        "${dropAll(list, listOf(3))} $list",
        "${dropAll(set, setOf(3, 9))} $set",
        describe(mutableListOf("a", "b", "a")),
        describe(linkedSetOf("a", "b")),
    ).joinToString("\n")
}
