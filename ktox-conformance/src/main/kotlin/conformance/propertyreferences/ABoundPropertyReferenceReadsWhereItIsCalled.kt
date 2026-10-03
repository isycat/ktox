package conformance.propertyreferences.aboundpropertyreferencereadswhereitiscalled

class Box(val n: Int) {
    var m = 2
}

object Cfg {
    val scale: Int = 3
}

fun read(f: () -> Int): Int = f()

fun probe(): String {
    val b = Box(4)
    val n = b::n
    val m = b::m
    val scale = Cfg::scale
    b.m = 5
    return "" + n() + "," + read(b::n) + "," + m() + "," + scale() + "," + read(Cfg::scale) + "," +
        listOf(b, Box(9)).map(Box::n)
}
