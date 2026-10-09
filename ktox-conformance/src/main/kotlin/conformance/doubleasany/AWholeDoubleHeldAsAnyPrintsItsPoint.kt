package conformance.doubleasany.awholedoubleheldasanyprintsitspoint

// A Double whose value is whole prints with its point wherever it is held - as an Any, in a list of mixed values, in a
// map's value, through a generic parameter - because it is a Double, not an Int; a sum of Doubles is one too.
class Box<T>(val value: T) {
    override fun toString(): String = "Box($value)"
}

fun describe(value: Any): String = "$value"

fun probe(): String {
    val xs = listOf(1, 2, 3)
    val any: Any = 3.0
    val mixed = listOf(1, 1.5 + 1.5, xs.sumOf { it * 0.5 }, "s")
    val byName = mapOf("whole" to 2.0, "half" to 2.5)
    return listOf(
        mixed.joinToString("|"),
        any,
        mixed,
        listOf<Any>(2.0, 1),
        byName,
        Box(4.0),
        Box(4),
        describe(1.0),
        describe(1),
        any == 3,
        any == 3.0,
    ).joinToString(" ")
}
