package conformance.objectexpressionsupertype.anoverridereadsitsownmemberaninheritedoneanddispatchessuper

open class Base(val n: Int) {
    open fun label(): String = "base" + n
}

fun probe(): String {
    val o = object : Base(7) {
        val tag: String = "t"
        override fun label(): String = super.label() + "/" + tag + "/" + n
    }
    return o.label()
}
