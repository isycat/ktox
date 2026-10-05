package conformance.toplevel.afunctionnamedlikeaclassiscalled

// A function named like a class is called, not constructed: the standard library's that make the interface they are
// named for - Sequence { }, Iterable { }, List(n) { }, MutableList(n) { } - and a program's own.
fun Greeting(name: String): String = "hi $name"

fun probe(): String {
    val sequence = Sequence { listOf(1, 2).iterator() }
    val iterable = Iterable { listOf(3, 4).iterator() }
    val held: Iterable<Int> = iterable
    return listOf(
        sequence.toList(),
        sequence.map { it * 2 }.toList(),
        iterable.toList(),
        iterable.map { it + 1 },
        held.count(),
        List(2) { it * 3 },
        MutableList(2) { "m$it" },
        Greeting("x"),
    ).joinToString("|")
}
