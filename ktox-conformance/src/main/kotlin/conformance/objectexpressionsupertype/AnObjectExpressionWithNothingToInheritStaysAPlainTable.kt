package conformance.objectexpressionsupertype.anobjectexpressionwithnothingtoinheritstaysaplaintable

fun probe(): String {
    val o = object { val a = 1; val b = 2 }
    return "" + o.a + o.b
}
