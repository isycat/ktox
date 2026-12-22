package conformance.programnames.amemberfunctionnamedasapropertyofthelibrary

class Sub {
    fun size(): Int = 7

    fun length(): Int = 8

    fun keys(): String = "k"
}

class Held(
    val items: List<Int>,
    val names: Map<String, Int>,
    val word: String,
) {
    fun count(): Int = items.size + names.size + word.length

    fun total(sub: Sub): Int = sub.size() + sub.length() + items.size
}

fun probe(): String {
    val h = Held(listOf(1, 2, 3), mapOf("a" to 1), "four")
    val s = Sub()
    val local = listOf(1, 2)
    return "${h.count()} ${h.total(s)} ${h.items.size} ${h.word.length} ${local.size} ${h.names.keys.size} ${s.keys()} ${s.size()}"
}
