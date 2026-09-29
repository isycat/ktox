package conformance.funinterfaceshapes.afuninterfacemethodwhosevarargisnotlast

fun interface Joiner {
    fun join(vararg parts: String, sep: String): String
}

fun interface Tagger {
    fun tag(head: String, vararg rest: Int): String
}

fun use(j: Joiner): String = j.join("a", "b", sep = "-") + j.join(sep = "+") + j.join(*arrayOf("x", "y", "z"), sep = "")

fun probe(): String {
    val tagger = Tagger { head, rest -> head + rest.size + rest.sum() }
    return use { parts, sep -> parts.joinToString(sep) + parts.size } + "," + tagger.tag("t", 1, 2, 3) + tagger.tag("u")
}
