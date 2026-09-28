package conformance.objectexpressionsupertype.anobjectexpressioncarriesthestateandmethodsofitsclasssuperty

open class Base(val n: Int) {
    fun twice(): Int = n * 2
}

fun probe(): String {
    val o = object : Base(21) { val extra = 1 }
    return "" + o.twice() + "/" + o.n + "/" + o.extra
}
