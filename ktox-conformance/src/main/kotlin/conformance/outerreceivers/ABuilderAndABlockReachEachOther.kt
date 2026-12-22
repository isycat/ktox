package conformance.outerreceivers.abuilderandablockreacheachother

class P(
    val name: String,
    val tags: List<String>,
) {
    val length = 99
}

fun probe(): String {
    val p = P("n", listOf("a", "b"))
    val s =
        buildString {
            append("<")
            with(p) {
                append(name)
                tags.forEach { append(it) }
            }
            p.apply { append(tags.size) }
            append(">")
        }
    val l =
        buildList {
            with(p) {
                add(name)
                addAll(tags)
            }
            add("end")
        }
    val three = p.run { "xy".run { listOf(1, 2, 3).run { "$name$size$length" } } }
    val m = mutableListOf(1)
    m.apply { p.apply { add(tags.size) } }
    return s + l.joinToString(",") + three + m
}
