package conformance.numericliteral.aloopoveralongrangecountsinlong

fun probe(): String {
    var total = 0L
    for (i in 0L until 3L) total += i * 2000000000
    return "" + total
}
