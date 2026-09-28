package conformance.varargandbuiltinextensionproperty.anextensionpropertyonabuiltinreceiverreadsthroughitsfreegett

val String.shout: String
    get() = this + "!"

val Int.twice: Int
    get() = this * 2

class Row(val text: String)

val String.row: Row
    get() = Row(this)

fun probe(): String {
    val s = "hey"
    return "hi".shout + " " + s.shout + " " + 21.twice + " " + "x".row.text
}
