package conformance.languageshapes6.stringspaddingformatlinesprefixessubstringbeforelastignoreca

fun probe(): String {
    val s = "Hello, World"
    val padded = "7".padStart(3, '0') + "|" + "ab".padEnd(4, '.') + "|"
    val f = "%d-%s".format(5, "x") + "|" + "%05d".format(42) + "|" + "%3d|%-3d|".format(7, 7)
    val lines = "a\nb\nc".lines().size
    val pre = "prefix_name".removePrefix("prefix_") + "name.txt".removeSuffix(".txt")
    val last = "a.b.c".substringBeforeLast('.') + "," + "a.b.c".substringAfterLast('.')
    val eq = "ABC".equals("abc", ignoreCase = true)
    val letters = s.count { it.isLetter() }
    val onlyL = s.filter { it == 'l' }
    val chars = "dcba".toCharArray().sorted().joinToString("")
    val idx = s.indexOf("o", 5)
    val cap = "word".replaceFirstChar { it.uppercase() }
    return padded + f + lines + "|" + pre + "|" + last + "|" + eq + letters + onlyL + "|" + chars + idx + cap + "|" + s.lowercase() + s.uppercase().reversed() + "|" + "ab".repeat(3) + s.length
}
