package conformance.slotsharing.afilescopedpropertyrespellsbesideanoverrideofitsname

// A property and an overriding function of one name are two members of a class: a private property beside the
// override, and a property of an object expression, which nothing outside can name, keep their values while the
// override answers its calls.
interface Source {
    fun iterator(): Iterator<Int>
}

class Wrapped(private val iterator: () -> Iterator<Int>) : Source {
    override fun iterator(): Iterator<Int> = iterator.invoke()
}

fun countdown(from: Int): Iterator<Int> =
    object : Iterator<Int> {
        var next = from

        override fun hasNext(): Boolean = next > 0

        override fun next(): Int = next--
    }

fun probe(): String {
    val walked = buildList { for (x in Wrapped { listOf(1, 2).iterator() }.iterator()) add(x) }
    val counted = buildList { for (x in countdown(3)) add(x) }
    return "$walked $counted"
}
