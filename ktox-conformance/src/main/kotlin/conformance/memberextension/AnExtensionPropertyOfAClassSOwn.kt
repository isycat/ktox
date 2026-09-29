package conformance.memberextension.anextensionpropertyofaclasssown

class Frame(val edge: String) {
    val String.framed: String get() = edge + this + edge

    var Int.scaled: Int
        get() = this * factor
        set(value) {
            factor = value / this
        }

    var factor = 2

    fun show(text: String, n: Int): String {
        val first = text.framed + n.scaled
        n.scaled = n * 5
        return first + n.scaled + "ab".framed.length
    }
}

fun probe(): String {
    val frame = Frame("|")
    val outside = with(frame) { "x".framed + 3.scaled }
    return frame.show("t", 4) + outside
}
