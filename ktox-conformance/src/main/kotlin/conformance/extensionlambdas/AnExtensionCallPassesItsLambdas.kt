package conformance.extensionlambdas.anextensioncallpassesitslambdas

// A call to the program's own extension, or to a companion's function, passes every argument it is given: a trailing
// lambda, a lambda written in the parentheses, a lambda beside a named argument and a default.
class Tally(val count: Int) {
    companion object {
        fun make(seed: (Int) -> Int): Tally = Tally(seed(2))
    }
}

fun Tally.bump(step: (Int) -> Int): Tally = Tally(step(count))

fun List<Int>.sumBy(selector: (Int) -> Int): Int {
    var total = 0
    for (n in this) total += selector(n)
    return total
}

fun List<Int>.pick(keep: (Int) -> Boolean, combine: (Int, Int) -> Int): Int {
    val kept = filter(keep)
    return combine(kept.first(), kept.last())
}

fun String.around(prefix: String, suffix: String = ">", shape: (String) -> String): String = prefix + shape(this) + suffix

fun probe(): String {
    val numbers = listOf(4, 7, 9)
    val word = "kotlin"
    val tally = Tally(2)
    return listOf(
        numbers.sumBy { it * 2 }.toString(),
        numbers.pick({ it > 5 }) { first, second -> first + second }.toString(),
        word.around(prefix = "<") { it.uppercase() },
        word.around("[", "]", { it.reversed() }),
        tally.bump { it + 10 }.count.toString(),
        Tally.make { 40 + it }.count.toString(),
    ).joinToString("\n")
}
