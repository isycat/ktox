package conformance.windowedtransform.awindowedtransformanswerseachwindowstransform

fun probe(): String {
    val xs = listOf(1, 2, 3, 4, 5)
    val sums = xs.windowed(2) { it.sum() }
    val stepped = xs.windowed(3, 2) { it.joinToString("") }
    val partial = xs.windowed(3, 2, true) { it.size }
    return "" + sums + stepped + partial
}
