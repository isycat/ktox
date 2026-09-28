package conformance.languageshapes6.charactersarithmeticrangescodeandtochardigittointkindscompar

fun probe(): String {
    val c = 'a' + 2
    val d = 'z' - 'a'
    var run = ""
    for (ch in 'a'..'e') run += ch
    val code = 'A'.code
    val back = (code + 1).toChar()
    val n = '7'.digitToInt() + '3'.digitToInt()
    val kinds = "" + 'x'.isLetter() + '9'.isDigit() + 'Q'.isUpperCase() + ' '.isWhitespace()
    val cmp = ('b' > 'a') && ('a' < 'b')
    val inStr = 'l' in "hello"
    val up = 'q'.uppercaseChar()
    return "" + c + d + "|" + run + "|" + code + back + n + "|" + kinds + cmp + inStr + up + "|" + 'a'.compareTo('c') + ('c' - 1)
}
