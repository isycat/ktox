package conformance.enumdispatch.anenumanswersaninterfaceproperty

interface Named {
    val title: String

    val weight: Int
}

enum class Kind(override val title: String) : Named {
    SMALL("s"),
    LARGE("l"),
    ;

    override val weight: Int get() = (ordinal + 1) * 5
}

class Thing(override val title: String, override val weight: Int) : Named

fun show(named: Named): String = named.title + named.weight

fun probe(): String {
    val all: List<Named> = listOf(Kind.LARGE, Thing("t", 2), Kind.SMALL)
    return all.joinToString(",") { show(it) } + "|" + Kind.LARGE.weight + Kind.SMALL.title
}
