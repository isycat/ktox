package conformance.emittercalleerule.acallboundtothestandardlibrarysscopefunctionisneverclaimedby

class Sub(val n: Int) {
    fun measure(): Int = n
}

fun Sub.let(s: String): String = "sub-let:" + s

class Box(val items: List<Int>) {
    fun measure(): Int = items.size
}

fun Box.also(s: String): String = "box-also:" + s

fun probe(): String {
    val s = Sub(1)
    val b = Box(listOf(1, 2))
    val viaStdlib = s.let { it.let("x") }
    val chained = b.also { it.measure() }.measure()
    return viaStdlib + " " + chained + " " + b.also("t") + " " + s.let("y")
}
