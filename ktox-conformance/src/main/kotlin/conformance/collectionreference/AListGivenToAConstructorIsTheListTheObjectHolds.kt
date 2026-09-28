package conformance.collectionreference.alistgiventoaconstructoristhelisttheobjectholds

class Holder(val xs: MutableList<Int>)

fun probe(): String {
    val xs = mutableListOf<Int>()
    val h = Holder(xs)
    xs.add(1)
    h.xs.add(2)
    return "" + h.xs.size + "|" + xs.size
}
