package conformance.objectexpressionsupertype.adefaultedparameteronanobjectexpressionmembersurvives

fun probe(): String {
    val x = object { fun add(a: Int, b: Int = 10): Int = a + b }
    return "" + x.add(1) + "/" + x.add(1, 2)
}
