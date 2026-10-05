package conformance.programiterables.thestandardlibrarywalksaprogramsowniterable

// The standard library's functions over an Iterable walk a program's own class through the iterator it answers - as
// its own type and held as an Iterable - and a sequence's asIterable() view, answering what they answer for a list.
class Bag(private vararg val items: Int) : Iterable<Int> {
    override fun iterator(): Iterator<Int> = items.toList().iterator()
}

fun probe(): String {
    val bag = Bag(3, 1, 2)
    val held: Iterable<Int> = Bag(5, 4)
    val viewed = sequenceOf(7, 8, 9).asIterable()
    return listOf(
        bag.map { it * 2 },
        bag.filter { it > 1 }.sorted(),
        bag.count(),
        bag.sum(),
        bag.toList(),
        bag.first(),
        bag.joinToString("-"),
        held.maxOrNull(),
        held.toSet(),
        viewed.toList(),
        viewed.reversed(),
        bag.zip(held),
    ).joinToString("|")
}
