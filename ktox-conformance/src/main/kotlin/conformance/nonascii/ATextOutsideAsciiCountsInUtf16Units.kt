package conformance.nonascii.atextoutsideasciicountsinutf16units

// A String holding text outside ASCII is a sequence of UTF-16 units, as Kotlin's is: its length, its characters, a
// substring, its reverse, its case and its padding count those units.
fun probe(): String {
    val word = "\u00e9t\u00e9"
    val name = "Jos\u00e9 \u00d1u\u00f1ez"
    return listOf(
        word.length,
        word[0],
        word[1],
        word.substring(1),
        word.reversed(),
        word.uppercase(),
        name.take(4),
        name.padEnd(12, '.'),
        name.indexOf('\u00d1'),
        word.toCharArray().size,
        word.first().code,
        word == "\u00e9t\u00e9",
        name.split(' ').map { it.length },
        "\u00e9".repeat(3).length,
    ).joinToString("|")
}
