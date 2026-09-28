package conformance.collectionreference.amutablelistpassedtoafunctionisthecallerslist

fun addOne(xs: MutableList<Int>) {
    xs.add(1)
}

fun probe(): String {
    val xs = mutableListOf<Int>()
    addOne(xs)
    addOne(xs)
    return "" + xs.size
}
