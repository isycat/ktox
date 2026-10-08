package conformance.mutatorresults.amutablelistsmutatorsanswerkotlinsresults

// Kotlin's mutators answer something: `add` whether the collection changed (always, for a list; only for a new element,
// for a set), `remove` whether the element was there, `addAll`/`removeAll`/`retainAll` whether anything changed,
// `removeAt` the element taken out, `set` the element replaced - and `add(index, element)` nothing at all.

fun probe(): String {
    val lines = mutableListOf<String>()
    val list = mutableListOf(3, 1, 2)
    lines.add("add " + list.add(5) + " " + list)
    lines.add("add again " + list.add(5) + " " + list)
    lines.add("remove " + list.remove(1) + " " + list.remove(9) + " " + list)
    lines.add("addAll " + list.addAll(listOf(7, 8)) + " " + list.addAll(emptyList()) + " " + list)
    lines.add("removeAll " + list.removeAll(listOf(7, 8)) + " " + list.removeAll(listOf(42)) + " " + list)
    lines.add("retainAll " + list.retainAll(listOf(3, 5)) + " " + list.retainAll(listOf(3, 5)) + " " + list)
    lines.add("removeAt " + list.removeAt(0) + " " + list)
    lines.add("set " + list.set(0, 6) + " " + list)
    list.add(0, 9)
    lines.add("add at " + list)
    val set = mutableSetOf("a", "b")
    lines.add("set add " + set.add("c") + " " + set.add("a") + " " + set)
    lines.add("set remove " + set.remove("a") + " " + set.remove("zz") + " " + set)
    lines.add("set addAll " + set.addAll(listOf("b", "d")) + " " + set.addAll(listOf("b")) + " " + set)
    lines.add("set removeAll " + set.removeAll(listOf("d", "q")) + " " + set.removeAll(listOf("q")) + " " + set)
    lines.add("set retainAll " + set.retainAll(listOf("c")) + " " + set.retainAll(listOf("c")) + " " + set)
    val taken = if (list.add(4)) "took" else "refused"
    lines.add(taken + " " + list)
    return lines.joinToString("|")
}
