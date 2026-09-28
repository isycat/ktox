package conformance.listplusassign.plusassignonamutablelistanswerswhatkotlinanswers

fun fill(target: MutableList<Int>) {
    target += 9
}

fun probe(): String {
    val xs = mutableListOf(1)
    val alias = xs
    xs += 2
    xs -= 1
    fill(xs)
    var ro: List<Int> = listOf(1)
    val kept = ro
    ro = ro + 2
    return "" + xs.size + "|" + alias.size + "|" + alias.joinToString(",") + "|" + ro.size + "|" + kept.size
}
