package conformance.collectioninterfaces.amutablecollectiontakeswhateveritis

fun <T> fill(target: MutableCollection<T>, items: List<T>): MutableCollection<T> {
    for (item in items) target.add(item)
    return target
}

fun <T> addTwice(target: MutableCollection<T>, item: T): String = "" + target.add(item) + target.add(item) + target.size

fun <T> drop(target: MutableCollection<T>, item: T): String {
    val once = target.remove(item)
    val twice = target.remove(item)
    return "" + once + twice + target
}

fun probe(): String {
    val list = mutableListOf(1)
    val set = mutableSetOf(1)
    val filledList = fill(list, listOf(1, 2, 2)).toString()
    val filledSet = fill(set, listOf(1, 2, 2)).toString()
    return filledList + filledSet + addTwice(mutableListOf<String>(), "a") +
        addTwice(mutableSetOf<String>(), "a") + drop(list, 2) + drop(set, 2) + list.size + set.size
}
