package conformance.scopetemporary.thesamecallsonavariablestillreachthevariable

class G(val n: Int) {
    var total = n
}

fun probe(): String {
    val g = G(1)
    val doubled = g.let { it.n * 2 }
    g.also { it.total += 5 }
    g.apply { total += 7 }
    return "" + doubled + "," + g.total
}
