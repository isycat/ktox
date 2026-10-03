package conformance.extensionshadow.astandardcallstaysstandardbesideasamenamedextension

// A program's extension may share a name with the standard library's function on the same receiver, with other
// parameters: each call reaches the function Kotlin binds it to.
fun List<Int>.sum(offset: Int): Int = fold(offset) { a, b -> a + b }

fun List<String>.count(extra: Int, predicate: (String) -> Boolean): Int = count(predicate) + extra

fun <T> List<T>.groupBy(tag: String, keySelector: (T) -> Int): Map<String, List<T>> = groupBy { "$tag${keySelector(it)}" }

fun probe(): String {
    val numbers = listOf(1, 2, 3)
    val words = listOf("a", "bb", "cc")
    return listOf(
        numbers.sum().toString(),
        numbers.sum(10).toString(),
        words.count { it.length == 2 }.toString(),
        words.count(100) { it.length == 2 }.toString(),
        words.groupBy { it.length }.toString(),
        words.groupBy("n") { it.length }.toString(),
    ).joinToString("\n")
}
