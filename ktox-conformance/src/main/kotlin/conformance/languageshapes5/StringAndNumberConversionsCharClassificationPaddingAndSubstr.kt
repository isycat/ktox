package conformance.languageshapes5.stringandnumberconversionscharclassificationpaddingandsubstr

fun probe(): String {
    val a = "42".toInt() + "8".toInt()
    val b = "x1".toIntOrNull() ?: -1
    val c = "3.5".toDouble() * 2
    val d = "2.5x".toDoubleOrNull()
    val e = 255.toString(16) + "," + 255.toString(2)
    val f = '7'.digitToInt() + 1
    val g = "a1 b".filter { it.isLetterOrDigit() } + "|" + 'q'.isLetter() + '9'.isDigit() + ' '.isWhitespace()
    val h = "7".padStart(3, '0') + "ab".repeat(2) + "x".padEnd(3, '.') + "|"
    val i = "key=value=x".substringAfter("=") + "," + "key=value=x".substringBefore("=") + "," + "a.b.c".substringAfterLast(".") + "," + "a.b.c".substringBeforeLast(".")
    val j = "a,b,c,d".split(",", limit = 2).joinToString("|") + "," + "one\ntwo".lines().size + "," + "abc".reversed() + "," + "prefix-x".commonPrefixWith("prefix-y")
    return "" + a + "|" + b + "|" + c + "|" + d + "|" + e + "|" + f + "|" + g + "|" + h + i + "|" + j
}
