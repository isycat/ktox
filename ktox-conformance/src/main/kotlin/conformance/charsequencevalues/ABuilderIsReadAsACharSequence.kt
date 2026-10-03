package conformance.charsequencevalues.abuilderisreadasacharsequence

// A StringBuilder is a CharSequence: passed as one, held in a list of them, or read as itself, it answers every
// CharSequence function, and every function taking a CharSequence, by the characters it holds.
fun describe(text: CharSequence): String =
    listOf(
        text.length.toString(),
        text[0].toString(),
        text.isEmpty().toString(),
        text.isBlank().toString(),
        text.first().toString(),
        text.last().toString(),
        text.indexOf('b').toString(),
        text.contains("b").toString(),
        text.startsWith("a").toString(),
        text.endsWith('c').toString(),
        text.subSequence(1, 2).toString(),
        text.count { it == 'b' }.toString(),
        text.any { it == 'c' }.toString(),
        text.map { it.uppercaseChar() }.joinToString(""),
        text.filter { it != 'b' }.toString(),
        text.reversed().toString(),
        text.trim().toString(),
        text.split("b").joinToString("/"),
        text.lines().size.toString(),
        text.toString(),
        "" + text,
        "<$text>",
    ).joinToString(",")

fun describeBuilder(text: StringBuilder): String =
    listOf(
        text.length.toString(),
        text[0].toString(),
        text.isEmpty().toString(),
        text.isBlank().toString(),
        text.first().toString(),
        text.last().toString(),
        text.indexOf("b").toString(),
        text.contains("b").toString(),
        text.startsWith("a").toString(),
        text.endsWith('c').toString(),
        text.subSequence(1, 2).toString(),
        text.count { it == 'b' }.toString(),
        text.any { it == 'c' }.toString(),
        text.map { it.uppercaseChar() }.joinToString(""),
        text.filter { it != 'b' }.toString(),
        text.trim().toString(),
        text.split("b").joinToString("/"),
        text.lines().size.toString(),
        text.toString(),
        "" + text,
        "<$text>",
    ).joinToString(",")

fun probe(): String {
    val builder = StringBuilder()
    builder.append("abc")
    val all: List<CharSequence> = listOf("xy", builder)
    return describe("abc") + "|" + describe(builder) + "|" + describeBuilder(builder) + "|" + all.map { it.length } + "|" +
        "abcb".contains(builder) + "|" + StringBuilder("q").append(builder) + "|" + buildString {
            append("ab")
            if (isNotEmpty() && startsWith("a")) append(last())
        }
}
