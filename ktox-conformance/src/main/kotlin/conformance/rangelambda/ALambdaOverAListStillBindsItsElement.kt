package conformance.rangelambda.alambdaoveraliststillbindsitselement

fun probe(): String {
    val xs = listOf(1, 2, 3)
    val doubled = xs.map { it * 2 }
    var seen = ""
    xs.forEach { seen = seen + it }
    return doubled.joinToString(",") + "|" + seen
}
