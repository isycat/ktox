package conformance.stringindent.atextisitslinesbreakbybreak

fun probe(): String {
    val texts = listOf("", "a", "a\n", "\n", "a\nb", "a\r\nb\r\n", "a\rb", "\n\na\n\n")
    return texts.joinToString("|") { text -> "" + text.lines().size + ":" + text.lines().joinToString("/") { "[" + it + "]" } } +
        "|" + "x\ny\n".lineSequence().count()
}
