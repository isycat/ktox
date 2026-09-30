package conformance.chararrays.acharcollectionbecomesachararray

fun probe(): String {
    val fromList = listOf('a', 'b').toCharArray().concatToString()
    val fromString = "xyz".toCharArray()
    val joined = fromString.joinToString("-")
    val reversed = "abc".toCharArray().reversed().joinToString("")
    val ofChars = charArrayOf('q', 'r').concatToString()
    val fromSet = setOf('m', 'n').toCharArray().size
    val counted = "hello".toCharArray().count { it == 'l' }
    val mapped = listOf('1', '2').toCharArray().map { it.digitToInt() }
    return "" + fromList + joined + reversed + ofChars + fromSet + counted + mapped + fromString.toList()
}
