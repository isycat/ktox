package conformance.objectexpressionsupertype.agenericsupertypestripsitstypeargumentsfromtheconstructorcal

open class Box<T>(val v: T)

fun probe(): String {
    val o = object : Box<Int>(1) {}
    return "" + o.v
}
