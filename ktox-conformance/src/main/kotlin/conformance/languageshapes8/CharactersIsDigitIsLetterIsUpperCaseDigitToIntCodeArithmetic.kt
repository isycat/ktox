package conformance.languageshapes8.charactersisdigitisletterisuppercasedigittointcodearithmetic

fun probe(): String {
    val s = "Hello World 42!"
    val digits = s.filter { it.isDigit() }
    val letters = s.count { it.isLetter() }
    val upper = s.filter { it.isUpperCase() }
    val sum = digits.sumOf { it.digitToInt() }
    val codes = "AZ".map { it.code }
    val shifted = "abc".map { it + 1 }.joinToString("")
    val fromCode = Char(72).toString() + 105.toChar()
    val caesar = "xyz".map { 'a' + (it - 'a' + 3) % 26 }.joinToString("")
    val ws = " \t".all { it.isWhitespace() }
    val cmp = 'a' < 'b'
    val range = ('a'..'e').joinToString("")
    val title = "hello world".split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }
    return digits + letters + upper + sum + codes + shifted + fromCode + caesar + ws + cmp + range + "|" + title
}
