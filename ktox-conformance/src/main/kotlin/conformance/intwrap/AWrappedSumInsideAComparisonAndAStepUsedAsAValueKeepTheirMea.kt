package conformance.intwrap.awrappedsuminsideacomparisonandastepusedasavaluekeeptheirmea

fun probe(): String {
    val x = 5
    val y = 3
    var c = Int.MAX_VALUE
    val old = c++
    var d = Int.MAX_VALUE
    val new = ++d
    return "${x + 1 > y}|${x - 9 > y}|${if (x + y > 7) "big" else "small"}|$old|$c|$new|$d"
}
