package conformance.stringindent.anindentiscutandreplacedlinebyline

fun show(s: String): String = s.replace("\n", "/").replace(" ", "_")

fun probe(): String {
    val plain = "  a\n   b\n  c"
    val edged = "\n  a\n\n    b\n  "
    val blanks = "\n\n  a\n  b\n\n"
    return show(plain.replaceIndent("--")) + "|" + show(edged.replaceIndent(">")) + "|" + show(edged.trimIndent()) + "|" +
        show(blanks.replaceIndent("+")) + "|" + show(blanks.trimIndent()) + "|" + show(plain.replaceIndent()) + "|" +
        show(plain.prependIndent("..")) + "|" + show(edged.prependIndent("."))
}
