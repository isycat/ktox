package conformance.setreference.plusminusandtomutablesetleavethesettheyreadalone

fun probe(): String {
    val s = mutableSetOf(1, 2)
    val more = s + 3
    val less = s - 1
    val copy = s.toMutableSet()
    copy.add(9)
    return "" + s.size + "|" + more.size + "|" + less.size + "|" + copy.size
}
