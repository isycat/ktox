package conformance.fold.astringfoldsandreducesoveritscharacters

fun probe(): String {
    val hash = "quest_7".fold(7) { h, c -> (h * 31 + c.code) % 100003 }
    val indexed = "abc".foldIndexed("") { i, acc, c -> acc + i + c }
    val right = "abc".foldRight("") { c, acc -> acc + c }
    val rightIndexed = "abc".foldRightIndexed("") { i, c, acc -> acc + c + i }
    val running = "ab".runningFold("") { acc, c -> acc + c }.joinToString(",")
    val scanned = "ab".scan("") { acc, c -> acc + c }.joinToString(",")
    val max = "acb".reduce { acc, c -> if (c > acc) c else acc }
    val lastAt = "acb".reduceIndexed { i, acc, c -> if (i == 2) c else acc }
    val min = "bca".reduceRight { c, acc -> if (c < acc) c else acc }
    val runningMax = "acb".runningReduce { acc, c -> if (c > acc) c else acc }.joinToString("")
    return listOf(hash, indexed, right, rightIndexed, running, scanned, max, lastAt, min, runningMax)
        .joinToString("|")
}
