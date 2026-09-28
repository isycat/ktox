package conformance.languageshapes6.windowsandfoldswindowedchunkedzipwithnextflatmapindexedrunni

fun probe(): String {
    val xs = listOf(1, 2, 3, 4, 5)
    val w2 = xs.windowed(2)
    val w3 = xs.windowed(3, 2, partialWindows = true)
    val ch = xs.chunked(2)
    val zn = xs.zipWithNext { a, b -> b - a }
    val fmi = listOf("ab", "c").flatMapIndexed { i, s -> s.map { "" + i + it } }
    val rf = xs.runningFold(0) { acc, x -> acc + x }
    val rr = xs.runningReduce { acc, x -> acc * x }
    val fr = xs.foldRight("") { x, acc -> acc + x }
    val (ev, od) = xs.partition { it % 2 == 0 }
    val aw = listOf("a", "bb").associateWith { it.length }
    val tw = xs.takeWhile { it < 3 } + xs.dropWhile { it < 4 }
    val sm = xs.sumOf { it * it }
    val sc = xs.scan(1) { acc, x -> acc * x }
    return "" + w2 + "|" + w3 + "|" + ch + zn + "|" + fmi + "|" + rf + rr + "|" + fr + ev + od + "|" + aw + tw + sm + "|" + sc.last() + xs.reduce { a, b -> a + b }
}
