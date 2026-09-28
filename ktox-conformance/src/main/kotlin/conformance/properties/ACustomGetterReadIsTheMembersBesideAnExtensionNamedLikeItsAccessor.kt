package conformance.properties.acustomgetterreadisthemembersbesideanextensionnamedlikeitsaccessor

// pocket2 (2026-09-28): a read of a property whose getter is a method took an extension function spelled like that
// getter - `o.move` became `Unit2_getMove(o)`, a call to nil at runtime.
class Opt(val xs: List<String>) {
    val move: String get() = xs.last()
}

class Unit2

fun Unit2.getMove(i: Int): String? = "extension:$i"

fun probe(): String {
    val o = Opt(listOf("a", "b"))
    val u = Unit2()
    return o.move + "|" + u.getMove(1) + "|" + listOf(o, Opt(listOf("c"))).map { it.move }
}
