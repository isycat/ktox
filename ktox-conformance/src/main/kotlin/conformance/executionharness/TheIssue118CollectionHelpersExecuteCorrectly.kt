package conformance.executionharness.theissue118collectionhelpersexecutecorrectly

fun probe(): String {
    val base = listOf(1, 2, 2, 3)
    val spliced = base + listOf(4, 5)
    val appended = base + 9
    val minusAll = base - listOf(2)
    val minusFirst = base - 2
    return "${spliced.size}/${appended.size}/${minusAll.size}/${minusFirst.size}"
}
