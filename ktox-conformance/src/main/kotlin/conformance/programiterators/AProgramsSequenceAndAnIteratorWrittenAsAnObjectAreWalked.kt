package conformance.programiterators.aprogramssequenceandaniteratorwrittenasanobjectarewalked

class EvenIterator(private val count: Int) : Iterator<Int> {
    private var i = 0

    override fun hasNext() = i < count

    override fun next() = 2 * i++
}

class Evens(private val count: Int) : Sequence<Int> {
    override fun iterator(): Iterator<Int> = EvenIterator(count)
}

class Odds(private val count: Int) : Sequence<Int> {
    override fun iterator(): Iterator<Int> =
        object : Iterator<Int> {
            private var i = 0

            override fun hasNext() = i < count

            override fun next() = 2 * i++ + 1
        }
}

class Letters(private val text: String) : Iterable<Char> {
    override fun iterator(): Iterator<Char> =
        object : Iterator<Char> {
            private var at = 0

            override fun hasNext() = at < text.length

            override fun next() = text[at++]
        }
}

fun <T> walk(xs: Iterable<T>): List<T> = buildList { for (x in xs) add(x) }

fun <T> walkSequence(xs: Sequence<T>): List<T> = buildList { for (x in xs) add(x) }

// A program's own Sequence, and an `iterator()` that answers an object written in place, are walked by a `for` - held
// as the class or as the interface it implements - as a sequence of the library's is.
fun probe(): String =
    listOf(
        buildList<Int> { for (e in Evens(3)) add(e) },
        walkSequence(Evens(2)),
        buildList<Int> { for (e in Odds(3)) add(e) },
        walkSequence(Odds(2)),
        walkSequence(sequenceOf(7, 8)),
        buildList<Char> { for (c in Letters("ab")) add(c) },
        walk(Letters("xyz")),
    ).joinToString("|")
