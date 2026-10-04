package conformance.programiterators.aforloopwalksaprogramsiteratoranditerable

class Countdown(from: Int) : Iterator<Int> {
    private var left = from

    override fun hasNext() = left > 0

    override fun next() = left--
}

class Bag(private val items: List<String>) : Iterable<String> {
    override fun iterator(): Iterator<String> = items.iterator()
}

fun <T> walk(xs: Iterable<T>): List<T> = buildList { for (x in xs) add(x) }

fun <T> walkIterator(xs: Iterator<T>): List<T> = buildList { for (x in xs) add(x) }

// A `for` walks a program's own Iterator and Iterable - held as itself or as the interface it implements - as it walks
// a list and a list's iterator.
fun probe(): String =
    listOf(
        buildList { for (x in Countdown(3)) add(x) },
        walkIterator(Countdown(2)),
        buildList { for (x in listOf(1, 2).iterator()) add(x) },
        walkIterator(listOf(3, 4).iterator()),
        buildList { for (s in Bag(listOf("a", "b"))) add(s) },
        walk(Bag(listOf("c", "d"))),
        walk(listOf(5, 6)),
    ).joinToString("|")
