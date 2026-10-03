package conformance.cpptypes.anentryandacharsequencearetypesaprogramnames

// A program's own functions may take a map's entry and a CharSequence: types the standard library names, which every
// target spells as its own.
fun describe(entry: Map.Entry<String, Int>): String = "${entry.key}->${entry.value}"

fun heaviest(entries: List<Map.Entry<String, Int>>): Map.Entry<String, Int>? = entries.maxByOrNull { it.value }

fun shout(text: CharSequence): String = text.toString().uppercase()

fun firstOf(text: CharSequence): Char = text[0]

fun lengthOf(text: CharSequence): Int = text.length

fun probe(): String {
    val m = mapOf("a" to 1, "b" to 3, "c" to 2)
    return listOf(
        m.entries.joinToString { describe(it) },
        heaviest(m.entries.toList())?.let { describe(it) } ?: "none",
        shout("abc"),
        firstOf("xyz").toString(),
        lengthOf("four").toString(),
    ).joinToString("\n")
}
