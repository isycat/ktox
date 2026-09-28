package conformance.languageshapes4.aninnerclassreadsitsouterandisbuiltfromoutside

class Outer(val tag: String) {
    private val secret = 5

    inner class Inner(val n: Int) {
        fun label(): String = tag + n + secret

        fun outerTag(): String = this@Outer.tag.uppercase()
    }

    fun make(): Inner = Inner(7)
}

fun probe(): String {
    val outer = Outer("t")
    val other = outer.Inner(2)
    return outer.make().label() + "|" + other.label() + "|" + other.outerTag()
}
