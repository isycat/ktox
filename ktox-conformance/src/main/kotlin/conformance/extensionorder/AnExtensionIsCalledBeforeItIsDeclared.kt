package conformance.extensionorder.anextensioniscalledbeforeitisdeclared

// Kotlin resolves a top-level declaration from anywhere in its file: the extensions here are declared after the
// functions that call them, one of them generic and one calling another declared later still.
fun probe(): String {
    val words = listOf("ab", "cde", "f")
    return listOf(
        words.longest(),
        words.secondOrNone().toString(),
        "kotlin".shout(),
        7.halvedTwice().toString(),
    ).joinToString("\n")
}

fun List<String>.longest(): String = maxByOrNull { it.length } ?: ""

fun <T> List<T>.secondOrNone(): T? = if (size > 1) this[1] else null

fun String.shout(): String = uppercase().exclaimed()

fun String.exclaimed(): String = "$this!"

fun Int.halvedTwice(): Int = halved().halved()

fun Int.halved(): Int = this / 2
