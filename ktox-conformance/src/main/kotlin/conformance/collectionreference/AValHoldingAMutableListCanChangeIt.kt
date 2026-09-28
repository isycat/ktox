package conformance.collectionreference.avalholdingamutablelistcanchangeit

fun probe(): String {
    val xs = mutableListOf<Int>()
    xs.add(3)
    xs.add(4)
    xs[0] = 5
    xs.removeAt(1)
    return "" + xs.size + "|" + xs[0]
}
