package conformance.comparablecalls.acomparetocallanswersbythevaluestype

// A compareTo called by name answers by what the value is - a number, a Char, a Boolean, a String, an enum entry, a
// class of the program's - also through a type parameter bound to Comparable, which is how a generic max is written
// (an enum entry there is the value it crosses the wire as: docs/known-limitations.md).
enum class Size { SMALL, LARGE }

data class Version(val major: Int, val minor: Int) : Comparable<Version> {
    override fun compareTo(other: Version): Int = compareValuesBy(this, other, { it.major }, { it.minor })
}

fun <T : Comparable<T>> larger(a: T, b: T): T = if (a.compareTo(b) >= 0) a else b

fun <T : Comparable<T>> order(a: T, b: T): Int = a.compareTo(b).coerceIn(-1, 1)

fun probe(): String =
    listOf(
        3.compareTo(5),
        5L.compareTo(2L),
        2.5.compareTo(2.5),
        'a'.compareTo('c').coerceIn(-1, 1),
        true.compareTo(false),
        "pear".compareTo("peach").coerceIn(-1, 1),
        Size.SMALL.compareTo(Size.LARGE).coerceIn(-1, 1),
        Version(1, 2).compareTo(Version(1, 10)),
        larger(3, 7),
        larger("kiwi", "apple"),
        larger(2.5, -1.0),
        larger('x', 'b'),
        larger(Version(2, 0), Version(1, 9)),
        order(10, 9),
        order("a", "b"),
        order(1L, 1L),
    ).joinToString("|")
