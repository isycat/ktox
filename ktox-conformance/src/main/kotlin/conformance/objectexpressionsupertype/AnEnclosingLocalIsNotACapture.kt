package conformance.objectexpressionsupertype.anenclosinglocalisnotacapture

open class Base(val n: Int)

fun probe(): String {
    val bonus = 5
    val o = object : Base(2) { val total = bonus + 1 }
    return "" + o.total + "/" + o.n
}
