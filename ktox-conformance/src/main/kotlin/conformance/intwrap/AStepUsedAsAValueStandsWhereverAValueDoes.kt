package conformance.intwrap.astepusedasavaluestandswhereveravaluedoes

    class Tally(var n: Int) {
    fun bump(): Int = n++

    fun back(): Int {
        return n--
    }
}

fun probe(): String {
    var c = Int.MAX_VALUE
    val old = c++
    var d = Int.MAX_VALUE
    val new = ++d
    var i = 0
    val xs = intArrayOf(10, 20, 30)
    val at = xs[i++]
    val s = "S" + i++
    val picked = listOf(1, 2, 3).map { i++ }
    listOf(1, 2).forEach { i++ }
    val branch = if (i > 0) i++ else -1
    val chosen =
        when (i) {
            8 -> i++
            else -> -1
        }
    run { i++ }
    val t = Tally(Int.MAX_VALUE)
    val bumped = t.bump()
    val returned = t.back()
    var f = 16777216f
    val fo = f++
    var g = 16777216f
    val gn = ++g
    var l = 9007199254740000L
    val lo = l++
    var e = Int.MIN_VALUE
    val eo = e--
    return "$old|$c|$new|$d|$at|$s|$picked|$branch|$chosen|$i|$bumped|${t.n}|$returned|$fo|$f|$gn|$g|$lo|$l|$eo|$e"
}
