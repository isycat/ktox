package conformance.stringtonumber.atextisreadasadoubleasthejvmreadsit

// A String's toDouble reads what the JVM's parser reads - whitespace around the number, NaN and Infinity, a trailing
// type letter, a hexadecimal number with its binary exponent - and throws a NumberFormatException for anything else,
// where toDoubleOrNull answers null.
fun probe(): String {
    val texts =
        listOf(
            " 1.5 ", "\t-2e3\n", "NaN", "-Infinity", "+Infinity", "1.5f", "2D", ".5", "1.", "1.e2", "0x1p3", "-0x1.8p1",
            "0x.8p1", "", "   ", "1.5abc", "0x10", "abc", "1e", "--1", "Infinityf", "-0",
        )
    val read = texts.joinToString(",") { it.toDoubleOrNull().toString() }
    val thrown = texts.joinToString("") { text -> runCatching { text.toDouble() }.fold({ "." }, { "x" }) }
    val floats = listOf("16777217".toFloat().toString(), " 0.25 ".toFloatOrNull().toString(), "x".toFloatOrNull().toString())
    return listOf(read, thrown, floats.joinToString(",")).joinToString("|")
}
