package conformance.calleedefaults.adefaultreadsthefunctionsownscope

// Kotlin evaluates a parameter's default in the function it belongs to: a default may read another parameter, the
// receiver, or a private member of the class the function is in - none of which the call site has.
fun window(items: List<Int>, from: Int = 0, to: Int = items.size): List<Int> = items.subList(from, to)

fun List<String>.tail(from: Int = size - 2, sep: String = ","): String = drop(from).joinToString(sep)

fun String.padded(width: Int = length + 2, pad: Char = '.'): String = padEnd(width, pad)

class Shelf(private val capacity: Int) {
    fun fill(count: Int = capacity, label: (Int) -> String = { "#$it" }): List<String> = (1..count).map(label)
}

fun probe(): String {
    val xs = listOf(1, 2, 3, 4)
    return listOf(
        window(xs).toString(),
        window(xs, 1).toString(),
        window(xs, to = 2).toString(),
        listOf("a", "b", "c").tail(),
        listOf("a", "b", "c").tail(sep = "|"),
        "ab".padded(),
        "ab".padded(pad = '-'),
        Shelf(3).fill().toString(),
        Shelf(3).fill(2) { "n$it" }.toString(),
        Shelf(2).fill(label = { "L$it" }).toString(),
    ).joinToString("\n")
}
