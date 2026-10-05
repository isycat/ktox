package conformance.varargnulls.avarargholdsthenullsitisgiven

// A vararg holds every argument it is given, a null as much as any: at the start, between values, last, alone, as
// every argument, and through a spread array that holds them; its size counts them all. A null beside a spread is an
// argument too, to the vararg and to the parameter before it.
fun <T> held(vararg items: T): String = "${items.size}:${items.toList()}"

fun nullable(vararg items: String?): String = "${items.size}:${items.count { it == null }}:${items.joinToString("/")}"

fun labelled(label: String?, vararg items: String?): String = "$label:${items.size}:${items.lastOrNull()}"

fun probe(): String {
    val spread = arrayOf("a", null, "b")
    return listOf(
        held(1, null, 2),
        held(null, 1),
        held(1, null),
        held<Int?>(null),
        held<Int?>(null, null),
        held<Int>(),
        nullable("x", null),
        nullable(*spread),
        nullable(null, *spread, null),
        labelled(null, *spread),
        labelled(null, *spread, null),
    ).joinToString(" ")
}
