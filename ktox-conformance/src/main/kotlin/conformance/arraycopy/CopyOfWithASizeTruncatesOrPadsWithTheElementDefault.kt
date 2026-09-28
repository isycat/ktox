package conformance.arraycopy.copyofwithasizetruncatesorpadswiththeelementdefault

fun probe(): String {
    val a = intArrayOf(1, 2, 3)
    val padded = a.copyOf(5)
    val flags = booleanArrayOf(true).copyOf(2)
    val names = arrayOf("a").copyOf(3)
    return "" + padded[3] + padded[4] + padded.size + "," + a.copyOf(2).size + "," + flags[1] + "," +
        names[0] + "," + (names[2] == null)
}
