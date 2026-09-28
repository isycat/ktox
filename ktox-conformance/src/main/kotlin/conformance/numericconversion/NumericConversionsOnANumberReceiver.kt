package conformance.numericconversion.numericconversionsonanumberreceiver

fun probe(): String {
    val d = -1.9
    val f = 2.7f
    return "${d.toInt()},${d.toLong()},${f.toInt()},${d.toFloat()}," +
        "${7.toDouble()},${(-7).toFloat()}"
}
