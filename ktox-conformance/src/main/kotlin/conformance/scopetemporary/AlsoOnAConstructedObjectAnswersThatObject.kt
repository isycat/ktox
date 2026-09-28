package conformance.scopetemporary.alsoonaconstructedobjectanswersthatobject

class G(val n: Int) {
    var total = n
}

fun probe(): String {
    val g = G(3).also { it.total += 10 }
    return "" + g.total + "," + g.n
}
