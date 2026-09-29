package conformance.stringindent.amarginiscutlinebyline

fun show(s: String): String = s.replace("\n", "/").replace(" ", "_")

fun probe(): String {
    val plain = "  |a\n   |b\n  c"
    val edged = "\n\n  |a\n\n  >b\n  \n"
    return show(plain.trimMargin()) + "|" + show(edged.trimMargin()) + "|" + show(edged.trimMargin(">")) + "|" +
        show(plain.replaceIndentByMargin("--")) + "|" + show(edged.replaceIndentByMargin("+", ">"))
}
