package conformance.collectionreference.alistassignedtoasecondnameisonelist

fun probe(): String {
    val a = mutableListOf(1)
    val b = a
    b.add(2)
    return "" + a.size + "|" + a[1]
}
