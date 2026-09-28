package conformance.scopetemporary.applyonaconstructedobjectandonalistliteral

class G(val n: Int) {
    var total = n
}

fun probe(): String {
    val g = G(3).apply { total += 20 }
    val items = mutableListOf(1).apply { add(2) }
    return "" + g.total + "," + items.size
}
