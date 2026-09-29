package conformance.collectioninterfaces.anarrayissearchedandreducedfromtheright

fun probe(): String {
    val sorted = arrayOf(1, 3, 5, 7)
    val ints = intArrayOf(2, 4, 6)
    val words = arrayOf("a", "b", "c")
    val none = arrayOf<Int>()
    return "" + sorted.binarySearch(5) + sorted.binarySearch(4) + ints.binarySearch(6) + ints.binarySearch(1) + "|" +
        words.reduceRight { word, acc -> acc + word } + words.reduceRightOrNull { word, acc -> acc + word } +
        none.reduceRightOrNull { n, acc -> acc + n } + "|" +
        words.reduceRightIndexed { index, word, acc -> acc + index + word } +
        words.reduceRightIndexedOrNull { index, word, acc -> acc + index + word } +
        none.reduceRightIndexedOrNull { index, n, acc -> acc + index + n } + "|" +
        words.foldRight("z") { word, acc -> acc + word } + ints.foldRight(0) { n, acc -> acc * 10 + n } +
        words.foldRightIndexed("") { index, word, acc -> acc + index + word }
}
