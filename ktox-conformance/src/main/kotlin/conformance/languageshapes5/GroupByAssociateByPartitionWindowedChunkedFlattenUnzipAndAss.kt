package conformance.languageshapes5.groupbyassociatebypartitionwindowedchunkedflattenunzipandass

fun probe(): String {
    val words = listOf("apple", "avocado", "banana", "blueberry", "cherry")
    val byFirst = words.groupBy { it[0] }
    val lengths = words.associateBy({ it }, { it.length })
    val (long, short) = words.partition { it.length > 5 }
    val windows = listOf(1, 2, 3, 4, 5).windowed(2).map { it.sum() }
    val chunks = listOf(1, 2, 3, 4, 5).chunked(2).map { it.joinToString("+") }
    val flat = listOf(listOf(1, 2), listOf(3), emptyList()).flatten()
    val pairs = listOf("a" to 1, "b" to 2)
    val (names, nums) = pairs.unzip()
    val assoc = words.associateWith { it.length }.filterValues { it == 6 }.keys.joinToString(",")
    return byFirst.map { (k, v) -> "" + k + "=" + v.size }.joinToString(",") + "|" + lengths["banana"] + "|" + long.size + ":" + short.size + "|" + windows.joinToString(",") + "|" + chunks.joinToString(";") + "|" + flat.joinToString(",") + "|" + names.joinToString("") + nums.sum() + "|" + assoc
}
