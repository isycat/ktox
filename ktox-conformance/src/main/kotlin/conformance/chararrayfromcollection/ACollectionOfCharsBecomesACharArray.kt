package conformance.chararrayfromcollection.acollectionofcharsbecomesachararray

// A collection of chars becomes a NEW CharArray of them, in order: a list's, a set's, a String's own.
fun probe(): String {
    val list = mutableListOf('k', 't')
    val fromList = list.toCharArray()
    list.add('x')
    val fromSet = linkedSetOf('o', 'x', 'o').toCharArray()
    val fromString = "ab".toCharArray()
    return listOf(
        fromList.joinToString(""),
        fromList.size.toString(),
        fromSet.joinToString("-"),
        fromString[1].toString(),
    ).joinToString("\n")
}
