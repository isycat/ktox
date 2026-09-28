package conformance.objectexpressionsupertype.overloadsofanobjectexpressionemitandrouteundertheirownnames

fun probe(): String {
    val x =
        object {
            fun f(a: Int): Int = a
            fun f(a: Int, b: Int): Int = a + b
        }
    return "" + x.f(1) + x.f(2, 3)
}
