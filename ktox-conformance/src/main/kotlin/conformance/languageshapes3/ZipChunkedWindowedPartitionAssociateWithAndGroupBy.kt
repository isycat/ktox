package conformance.languageshapes3.zipchunkedwindowedpartitionassociatewithandgroupby

fun probe(): String {
    val xs = listOf(5, 3, 8, 1, 9, 2)
    val names = listOf("ann", "bob", "cy")
    val zipped = names.zip(xs).joinToString(",") { (n, x) -> n + x }
    val zipped2 = names.zip(xs) { n, x -> n.length + x }.sum()
    val chunks = xs.chunked(4).joinToString(";") { it.joinToString("") }
    val windows = xs.windowed(3, 2).map { it.sum() }.joinToString(",")
    val (evens, odds) = xs.partition { it % 2 == 0 }
    val byLen = names.associateWith { it.length }.entries.joinToString(",") { it.key + "=" + it.value }
    val grouped = xs.groupBy { it % 3 }.mapValues { it.value.size }.entries.joinToString(",") { "" + it.key + ":" + it.value }
    return zipped + "|" + zipped2 + "|" + chunks + "|" + windows + "|" + evens + odds + "|" + byLen + "|" + grouped
}
