package conformance.languageshapes2.foldreducerunningfoldfoldindexedreducerightandscan

fun probe(): String {
    val xs = listOf(1, 2, 3, 4)
    return "" + xs.fold(10) { acc, x -> acc + x } + "|" + xs.reduce { acc, x -> acc * x } + "|" + xs.runningFold(0) { acc, x -> acc + x }.joinToString(",") + "|" +
        xs.foldIndexed(0) { i, acc, x -> acc + i * x } + "|" + xs.reduceRight { x, acc -> x - acc } + "|" + xs.scan(1) { acc, x -> acc * x }.joinToString(",")
}
