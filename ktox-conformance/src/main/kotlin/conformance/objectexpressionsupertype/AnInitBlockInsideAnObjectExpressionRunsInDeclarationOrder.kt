package conformance.objectexpressionsupertype.aninitblockinsideanobjectexpressionrunsindeclarationorder

fun probe(): String {
    val o = object {
        var n = 1
        init { n = n + 41 }
    }
    return "" + o.n
}
