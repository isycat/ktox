package conformance.languageshapes9.stringsnestedtemplatesescapessplitwithalimitlineschunkedandw

fun initials(name: String): String = name.split(" ").joinToString("") { it.first().uppercase() }

fun probe(): String {
    val who = "ada lovelace"
    val t = "Hi ${initials(who)}, ${who.length} chars, ${if (who.startsWith("a")) "a-name" else "other"}"
    val esc = "tab\there \"q\" \$x back\\slash"
    val limited = "a,b,c,d".split(",", limit = 2)
    val lines = "one\ntwo\n\nfour".lines()
    val chunks = "abcdefg".chunked(3)
    val windows = "abcd".windowed(2)
    val rev = "stressed".reversed()
    val vowels = "education".filter { it in "aeiou" }
    val count = "banana".count { it == 'a' }
    val rep = "ab".repeat(3)
    val hex = "%x|%5s|%-4s|%03d".format(255, "r", "l", 7)
    val chars = "xyz".toCharArray().joinToString("-")
    return t + "|" + esc + "|" + limited + lines + chunks + windows + "|" + rev + vowels + count + rep + "|" + hex + "|" + chars
}
