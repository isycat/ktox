package conformance.languageshapes9.collectionbuildersandgroupingbuildlistbuildmapgroupingbyeach

fun probe(): String {
    val built =
        buildList {
            add(1)
            addAll(listOf(2, 3))
            add(0, 0)
        }
    val m =
        buildMap {
            put("a", 1)
            put("b", 2)
            putIfAbsent("a", 9)
        }
    val counts = "mississippi".groupingBy { it }.eachCount()
    val assoc = listOf("x" to 1, "y" to 2).associate { (k, v) -> v to k }
    val flat = listOf(listOf(1, 2), listOf(3)).flatMap { it.map { n -> n * 10 } }
    val zipped = listOf(1, 2, 3).zip(listOf(10, 20)) { a, b -> a + b }
    val windows = (1..5).toList().windowed(2, 2, partialWindows = true)
    val chunkSums = (1..7).toList().chunked(3) { it.sum() }
    val cache = mutableMapOf<String, Int>()
    val g1 = cache.getOrPut("k") { 7 }
    val g2 = cache.getOrPut("k") { 8 }
    val nums = mutableListOf(1, 2, 3, 4, 5, 6)
    nums.removeAll { it % 2 == 0 }
    val keep = mutableListOf(1, 2, 3, 4)
    keep.retainAll(listOf(2, 4, 6))
    val idx = listOf("a", "b", "c")
    val found = listOf(1, 3, 5, 7, 9).binarySearch(7)
    return "" + built + m + counts + assoc + "|" + flat + zipped + windows + chunkSums + "|" + g1 + g2 + nums + keep + idx.indices + idx.lastIndex + found
}
