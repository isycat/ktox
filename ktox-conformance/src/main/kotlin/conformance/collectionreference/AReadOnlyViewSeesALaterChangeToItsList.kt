package conformance.collectionreference.areadonlyviewseesalaterchangetoitslist

fun probe(): String {
    val m = mutableListOf(1)
    val r: List<Int> = m
    m.add(2)
    return "" + r.size + "|" + r[1]
}
