package conformance.ktox.apackagesegmentnamedliketheruntimenamespacestillreachesit

// A package with a segment spelled like a target's own runtime namespace (`ktox`: ktox-cpp's `ktox::List`, `ktox::Iterator`)
// still reaches that runtime from inside the package: C++ resolved `ktox::` written inside `namespace conformance::ktox`
// to the enclosing namespace, and nothing of the runtime was found. ktox's own runtime library lives in
// `com.isycat.ktox.runtime`, which is how it showed.
class Bag(private val items: MutableList<Int> = mutableListOf()) {
    fun add(x: Int): Bag {
        items.add(x)
        return this
    }

    fun sorted(): List<Int> = items.sorted()

    fun total(): Int = items.sumOf { it }
}

fun labels(xs: List<String>): Set<String> = xs.map { it.uppercase() }.toSet()

fun probe(): String {
    val bag = Bag().add(3).add(1).add(2)
    val text = StringBuilder()
    for (x in bag.sorted()) text.append(x)
    val byLength = mapOf("aa" to 2, "b" to 1).toList().sortedBy { it.second }.map { it.first }
    return listOf(bag.sorted(), text.toString(), labels(listOf("x", "y")), byLength, bag.total()).joinToString("|")
}
