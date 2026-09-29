package conformance.collectioninterfaces.asetthatmaybenullisansweredasitis

class Holder(val tags: Set<String>?) {
    fun held(): Set<String>? = tags

    fun grown(tag: String): Set<String> = (tags ?: emptySet()) + tag
}

interface Source {
    fun names(): Set<String>?
}

class Named(private val given: List<String>?) : Source {
    override fun names(): Set<String>? = given?.toSet()
}

fun maybe(flag: Boolean): Set<Int>? = if (flag) setOf(1, 2) else null

fun kindOf(value: Any?): String =
    when (value) {
        null -> "null"
        is Set<*> -> "set"
        is List<*> -> "list"
        else -> "other"
    }

fun probe(): String {
    val none = maybe(false)
    val some = maybe(true)
    val any: Any? = maybe(false)
    val sources: List<Source> = listOf(Named(null), Named(listOf("a", "a", "b")))
    return "" + none + some + some?.size + (none ?: emptySet<Int>()) + kindOf(none) + kindOf(some) + kindOf(any) +
        Holder(null).held() + Holder(setOf("a")).held() + kindOf(Holder(setOf("a")).held()) + Holder(null).grown("x") +
        kindOf(Holder(null).grown("x")) + sources.map { it.names() } + sources.map { kindOf(it.names()) } +
        listOf(1, 2).toSet().takeIf { it.size > 5 } + mapOf(1 to setOf(3))[9] + kindOf(mapOf(1 to setOf(3))[1])
}
