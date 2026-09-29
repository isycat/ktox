package conformance.collectionoperators.astringisaddedtoacollection

private val ws = listOf("b", "a")
private val tags: Set<String>? = null

fun reassigned(tag: String): String {
    var names = listOf("a")
    names += tag
    names -= "a"
    var marks = setOf("m")
    marks += tag
    marks += "m"
    marks -= "m"
    var text = "t"
    text += tag
    text += names
    return "" + names + marks + text
}

fun probe(): String {
    val tag = "x"
    return "" + (ws + tag) + (ws + "d") + (setOf("a") + tag) + (setOf("a") + "a") + ((tags ?: emptySet()) + tag) +
        (ws.filter { it > "a" } + tag) + ((if (tag.isEmpty()) ws else ws.reversed()) + tag) + (ws - tag) + (ws - "a") +
        (mapOf("a" to 1) - tag) + (mapOf("a" to 1) - "a") + (arrayOf("a") + tag).toList() + (ws + listOf(tag, tag)) +
        ("" + ws + tag) + (tag + ws) + (ws.plus(tag)) + ws.minus("b") + reassigned(tag)
}
