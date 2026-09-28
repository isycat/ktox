package conformance.languageshapes2.aninnerclassreadsitsouter

class Outer(val tag: String) {
    inner class Inner(val n: Int) {
        fun label(): String = tag + n
    }

    fun make(): Inner = Inner(7)
}

fun probe(): String = Outer("t").make().label() + "|" + Outer("u").Inner(2).label()
