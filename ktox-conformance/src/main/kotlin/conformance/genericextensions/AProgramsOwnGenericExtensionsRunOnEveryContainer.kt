package conformance.genericextensions.aprogramsowngenericextensionsrunoneverycontainer

// A program's own generic extensions over the collection interfaces, called before they are declared: a function type
// whose parameters are named, a lambda whose result is nullable, and a destination whose type Kotlin infers.
fun probe(): String {
    val out = mutableListOf<String>()
    val list = listOf(3, 1, 2)
    val set: Set<Int> = linkedSetOf(5, 4)

    out += "indexed into a list ${list.collectIndexed(mutableListOf(0)) { index, value -> if (index == 1) null else value * 10 }}"
    out += "indexed into a set ${set.collectIndexed(mutableSetOf<Int>()) { index, value -> index + value }}"
    out += "first kept ${list.firstKept { value -> if (value < 3) "small $value" else null }}"
    out += "none kept ${set.firstKept { value -> if (value > 9) value else null }}"
    out += "paired ${list.pairedWith(set) { left: Int, right: Int -> left * right }}"
    return out.joinToString("\n")
}

fun <T, R : Any, C : MutableCollection<in R>> Iterable<T>.collectIndexed(destination: C, transform: (index: Int, value: T) -> R?): C {
    var index = 0
    for (item in this) {
        val mapped = transform(index++, item)
        if (mapped != null) destination.add(mapped)
    }
    return destination
}

fun <T, R : Any> Iterable<T>.firstKept(transform: (value: T) -> R?): R? {
    for (item in this) {
        val kept = transform(item)
        if (kept != null) return kept
    }
    return null
}

fun <T, U, R> Iterable<T>.pairedWith(other: Iterable<U>, combine: (left: T, right: U) -> R): List<R> {
    val result = mutableListOf<R>()
    val others = other.iterator()
    for (item in this) {
        if (!others.hasNext()) break
        result.add(combine(item, others.next()))
    }
    return result
}
