package conformance.sizedfactory.listandmutablelistbuildfromaninitializer

fun probe(): String {
    val xs = List(3) { it + 1 }
    val ys = MutableList(2) { it * 10 }
    ys.add(99)
    return "" + xs[0] + xs[2] + xs.size + "," + ys[1] + ys[2] + ys.size
}
