package conformance.elementequality.scalarandidentityclasssitesstaycomparerfree

fun probe(): String {
    val c = listOf(1, 2).contains(2)
    val d = listOf(1, 1).distinct().size
    val m = mapOf("a" to 1).containsKey("a")
    return "$c/$d/$m"
}
