package conformance.numbervalues.anumberkeepsthekindofitsvalue

// A value typed Number is still the number it was: it prints, converts and compares as that number, a check asks it
// what it holds, and a smart cast takes that number out.
fun kind(n: Number): String =
    when (n) {
        is Int -> "an Int $n"
        is Double -> "a Double $n"
        else -> "another $n"
    }

fun half(n: Number): Number = if (n is Int) n / 2 else n.toDouble() / 2

fun probe(): String {
    val numbers: List<Number> = listOf(7, 2.5, -1.75)
    val boxed: Any = 12
    val word: Any = "twelve"
    val mixed = listOf<Any>(1, "a", 2.5, 'c')
    val n: Number = 7
    val m: Number = 7
    val doubles = numbers.map { it.toDouble() }
    val asNumber = (boxed as Number).toDouble() / 8
    val wordAsNumber = (word as? Number)?.toInt()
    return "$numbers ${numbers.map { kind(it) }} ${numbers.map { it.toInt() }} $doubles " +
        "${numbers.map { it.toLong() }} ${numbers.map { half(it) }} ${boxed is Number} ${word is Number} " +
        "$asNumber $wordAsNumber " +
        "${mixed.filterIsInstance<Number>()} ${n == m} ${n.hashCode()} $n!"
}
