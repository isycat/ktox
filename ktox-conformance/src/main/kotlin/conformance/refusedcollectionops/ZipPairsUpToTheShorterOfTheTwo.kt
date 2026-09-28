package conformance.refusedcollectionops.zippairsuptotheshorterofthetwo

fun probe(): String {
    val names = listOf("a", "b", "c")
    val counts = listOf(1, 2)
    return "${names.zip(counts).size}"
}
