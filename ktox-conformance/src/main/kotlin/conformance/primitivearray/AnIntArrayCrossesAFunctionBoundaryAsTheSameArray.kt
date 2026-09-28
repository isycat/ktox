package conformance.primitivearray.anintarraycrossesafunctionboundaryasthesamearray

fun bump(xs: IntArray) {
    xs[0] = xs[0] + 10
}

fun make(): IntArray = intArrayOf(1, 2, 3)

fun probe(): String {
    val xs = make()
    bump(xs)
    val empty = intArrayOf()
    return "" + xs[0] + "," + xs.size + "," + empty.size
}
