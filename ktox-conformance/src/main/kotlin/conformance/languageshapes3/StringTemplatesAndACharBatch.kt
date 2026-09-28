package conformance.languageshapes3.stringtemplatesandacharbatch

fun probe(): String {
    val name = "Ada"
    val n = 3
    val items = listOf(1, 2)
    val t = "hi $name, ${n * 2} items: ${items.joinToString("/")} ${if (n > 2) "many" else "few"} ${items.size}${'$'}"
    val chars = "abc".map { it + 1 }.joinToString("") + "abc".reversed() + "a-b-c".split("-").size + "x".repeat(3) + "Hello".lowercase().count { it == 'l' }
    val c = 'a' + 2
    val cmp = "" + ("apple" < "banana") + "abc".compareTo("abd") + "b".compareTo("a")
    val lines = "l1\nl2\nl3".lines().size
    val trimmed = "  pad  ".trim() + "|" + "xxhixx".trim('x') + "|" + "hello".replaceFirstChar { it.uppercase() } + "|" + "a,b,,c".split(",").filter { it.isNotEmpty() }.size
    return t + "|" + chars + c + "|" + cmp + "|" + lines + "|" + trimmed
}
