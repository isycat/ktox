package conformance.languageshapes2.alambdadestructuresitsparameter

fun probe(): String {
    val pairs = listOf(1 to "a", 2 to "b")
    return pairs.joinToString(",") { (n, s) -> "" + n + s } + "|" + mapOf("x" to 1).map { (k, v) -> k + v }.joinToString(",")
}
