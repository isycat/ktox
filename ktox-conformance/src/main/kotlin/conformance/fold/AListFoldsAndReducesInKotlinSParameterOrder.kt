package conformance.fold.alistfoldsandreducesinkotlinsparameterorder

fun probe(): String {
    val xs = listOf("a", "b", "c")
    val none = emptyList<String>()
    return listOf(
        xs.fold("") { acc, e -> acc + e },
        xs.foldIndexed("") { i, acc, e -> acc + i + e },
        xs.foldRight("") { e, acc -> acc + e },
        xs.foldRightIndexed("") { i, e, acc -> acc + e + i },
        xs.runningFold("") { acc, e -> acc + e }.joinToString(","),
        xs.runningFoldIndexed("") { i, acc, e -> acc + i + e }.joinToString(","),
        xs.scan("") { acc, e -> acc + e }.joinToString(","),
        xs.scanIndexed("") { i, acc, e -> acc + i + e }.joinToString(","),
        xs.reduce { acc, e -> acc + e },
        xs.reduceIndexed { i, acc, e -> acc + i + e },
        xs.reduceRight { e, acc -> acc + e },
        xs.reduceRightIndexed { i, e, acc -> acc + e + i },
        none.reduceOrNull { acc, e -> acc + e } ?: "none",
        none.reduceIndexedOrNull { i, acc, e -> acc + i + e } ?: "none",
        none.reduceRightOrNull { e, acc -> acc + e } ?: "none",
        none.reduceRightIndexedOrNull { i, e, acc -> acc + e + i } ?: "none",
        xs.runningReduce { acc, e -> acc + e }.joinToString(","),
        xs.runningReduceIndexed { i, acc, e -> acc + i + e }.joinToString(","),
        none.runningReduce { acc, e -> acc + e }.size,
    ).joinToString("|")
}
