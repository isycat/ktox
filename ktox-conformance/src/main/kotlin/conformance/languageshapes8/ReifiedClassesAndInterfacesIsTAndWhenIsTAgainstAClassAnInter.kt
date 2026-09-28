package conformance.languageshapes8.reifiedclassesandinterfacesistandwhenistagainstaclassaninter

interface Named {
    val label: String
}

open class Animal(val legs: Int)

class Dog : Animal(4), Named {
    override val label: String get() = "dog"
}

class Cat : Animal(4)

class Robot : Named {
    override val label: String = "robot"
}

inline fun <reified T> countOf(items: List<Any>): Int = items.count { it is T }

inline fun <reified T> firstOf(items: List<Any>): T? = items.firstOrNull { it is T } as? T

inline fun <reified T> describe(x: Any): String =
    when (x) {
        is T -> "match"
        is String -> "string"
        else -> "other"
    }

inline fun <reified T> tally(items: List<Any>): String = items.filterIsInstance<T>().size.toString() + countOf<T>(items)

fun probe(): String {
    val zoo: List<Any> = listOf(Dog(), Cat(), Robot(), "x", 7, Dog())
    val a = countOf<Animal>(zoo)
    val b = countOf<Named>(zoo)
    val c = countOf<Cat>(zoo)
    val d = firstOf<Named>(zoo)?.label
    val e = firstOf<Robot>(listOf(Cat(), 3))?.label ?: "none"
    val f = describe<Animal>(Cat()) + describe<Animal>("s") + describe<Named>(3)
    val g = tally<Dog>(zoo) + tally<Named>(zoo)
    val h = countOf<List<*>>(listOf(listOf(1), mapOf(1 to 2), 1 to 2, "s"))
    val i = countOf<Pair<*, *>>(listOf(1 to 2, listOf(1, 2)))
    val j = countOf<Int>(listOf(1, 2.5, "4")) + countOf<Double>(listOf(2.5, "x"))
    return listOf(a, b, c, d, e, f, g, h, i, j).joinToString(" ")
}
