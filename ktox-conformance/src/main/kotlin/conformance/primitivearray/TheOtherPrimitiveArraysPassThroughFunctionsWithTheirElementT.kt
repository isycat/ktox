package conformance.primitivearray.theotherprimitivearrayspassthroughfunctionswiththeirelementt

fun total(xs: DoubleArray): Double {
    var s = 0.0
    for (x in xs) s += x
    return s
}

fun flip(xs: BooleanArray) {
    xs[0] = !xs[0]
}

fun second(xs: CharArray): Char = xs[1]

fun sumBytes(xs: ByteArray): Int = xs[0] + xs[1]

fun sumShorts(xs: ShortArray): Int = xs[0] + xs[1]

fun half(xs: FloatArray): Float = xs[0] / 2

fun probe(): String {
    val b = booleanArrayOf(false, true)
    flip(b)
    return "" + (total(doubleArrayOf(1.5, 2.0)) == 3.5) + "," + b[0] + "," + second(charArrayOf('a', 'b')) +
        "," + sumBytes(byteArrayOf(100, 100)) + "," + sumShorts(shortArrayOf(30000, 30000)) + "," +
        (half(floatArrayOf(1.5f)) == 0.75f)
}
