package conformance.enumbody.twoentriessharetheirfirstargument

enum class Pair2(val n: Int, val tag: String) {
    A(1, "a"),
    B(1, "b"),
    C(2, "c"),
}

fun probe(): String =
    Pair2.entries.joinToString(",") { it.name + it.n + it.tag + it.ordinal } + "|" + (Pair2.A == Pair2.B) + (Pair2.A == Pair2.A) +
        Pair2.valueOf("B").tag + "|" + Pair2.entries.filter { it.n == 1 }.map { it.tag }
