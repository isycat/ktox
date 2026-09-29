package conformance.memberextension.aninterfacedeclaresanextensionofitsown

interface Marker {
    val mark: String

    fun String.marked(): String = mark + this + mark

    fun stamp(text: String): String = text.marked()
}

class Star : Marker {
    override val mark: String = "*"
}

class Hash : Marker {
    override val mark: String = "#"

    override fun String.marked(): String = "<" + mark + this + ">"
}

fun probe(): String {
    val markers: List<Marker> = listOf(Star(), Hash())
    return markers.joinToString(",") { it.stamp("a") } + with(markers[1]) { "b".marked() }
}
