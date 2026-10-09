package conformance.regexes.aregexprintsitspattern

// A Regex prints as the pattern it was made from, options or not, which is also what `pattern` answers.
fun probe(): String {
    val plain = Regex("a+b")
    val loose = Regex("[xy]z", RegexOption.IGNORE_CASE)
    return listOf(plain.toString(), loose.toString(), plain.pattern == plain.toString(), "$plain|$loose").toString()
}
