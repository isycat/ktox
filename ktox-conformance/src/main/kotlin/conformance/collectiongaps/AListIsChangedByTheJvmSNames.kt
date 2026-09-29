package conformance.collectiongaps.alistischangedbythejvmsnames

fun <T> drop(from: MutableCollection<T>, which: (T) -> Boolean): Boolean = from.removeIf(which)

fun probe(): String {
    val list = mutableListOf(3, 1, 2, 3)
    val removed = list.removeIf { it == 3 }
    val none = list.removeIf { it > 9 }
    val doubled = mutableListOf(3, 1, 2)
    doubled.replaceAll { it * 2 }
    val set = mutableSetOf(3, 1, 2)
    val fromSet = set.removeIf { it < 3 }
    val either = mutableSetOf("a", "b")
    val eitherList = mutableListOf("a", "b", "a")
    return "" + removed + none + list + doubled + fromSet + set + drop(either) { it == "a" } + either +
        drop(eitherList) { it == "a" } + eitherList
}
