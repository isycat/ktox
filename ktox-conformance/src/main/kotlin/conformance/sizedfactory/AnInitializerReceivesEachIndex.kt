package conformance.sizedfactory.aninitializerreceiveseachindex

fun probe(): String {
    val squares = IntArray(3) { it * it }
    val names = Array(2) { "x$it" }
    return "" + squares[0] + squares[1] + squares[2] + squares.size + "," + names[0] + names[1] + names.size
}
