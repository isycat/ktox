package conformance.languageshapes.takeifandtakeunlessanswerthevalueornull

fun probe(): String {
    val n = 7
    return "" + n.takeIf { it > 5 } + "|" + n.takeIf { it > 9 } + "|" + n.takeUnless { it > 9 }
}
