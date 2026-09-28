package conformance.controlflowruntime.anincrementthatendsalambdacountsandanswersthevaluekotlingive

fun probe(): String {
    var n = 0
    listOf(1, 2, 3).forEach { n++ }
    var k = 10
    val olds = listOf(1, 2).map { k++ }
    var m = 0
    val news = listOf(1, 2).map { ++m }
    return "$n|" + olds.joinToString(",") + "|$k|" + news.joinToString(",")
}
