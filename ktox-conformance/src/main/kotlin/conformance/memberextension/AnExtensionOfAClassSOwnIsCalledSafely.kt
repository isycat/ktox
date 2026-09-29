package conformance.memberextension.anextensionofaclasssowniscalledsafely

class Shelf(val label: String) {
    fun String.tagged(by: String = "-", times: Int = 1): String = label + by.repeat(times) + this

    fun Int.tagged(): String = label + (this + 1)

    fun List<String>.tagged(): List<String> = map { it.tagged(times = 2) }

    fun all(text: String?, number: Int?, texts: List<String>): String =
        "" + text?.tagged() + text?.tagged("+") + number?.tagged() + texts.tagged() + texts.map { it.tagged(by = "=") }
}

object Registry {
    private val seen = mutableListOf<String>()

    fun String.register(): Int {
        seen += this
        return seen.size
    }

    fun both(a: String, b: String): String = "" + a.register() + b.register() + seen
}

fun probe(): String {
    val shelf = Shelf("s")
    return shelf.all("a", 1, listOf("b", "c")) + shelf.all(null, null, emptyList()) + Registry.both("x", "y") +
        with(Registry) { "z".register() }
}
