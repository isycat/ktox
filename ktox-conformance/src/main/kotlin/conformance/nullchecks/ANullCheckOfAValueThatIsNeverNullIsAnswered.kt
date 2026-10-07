package conformance.nullchecks.anullcheckofavaluethatisnevernullisanswered

// A null check of a value that is never null - Kotlin warns it is senseless, and allows it - answers false for `==` and
// true for `!=`, the value still evaluated.
class Counter {
    var calls = 0

    fun next(): String {
        calls++
        return "n"
    }
}

@Suppress("SENSELESS_COMPARISON")
fun probe(): String {
    val s = "x"
    val counter = Counter()
    val a = s == null
    val b = s != null
    val c = counter.next() == null
    val d = null != counter.next()
    val items = mutableListOf(1)
    val e = items == null
    return "$a $b $c $d $e ${counter.calls}"
}
