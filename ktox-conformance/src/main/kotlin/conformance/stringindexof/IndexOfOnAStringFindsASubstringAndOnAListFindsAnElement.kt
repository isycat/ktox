package conformance.stringindexof.indexofonastringfindsasubstringandonalistfindsanelement

fun probe(): String {
    val text = "abcde"
    val bySub = text.indexOf("cde")
    val byChar = text.indexOf('c')
    val missing = text.indexOf("zz")
    val repeated = "abcabc"
    val lastSub = repeated.lastIndexOf("abc")
    val lastChar = repeated.lastIndexOf('b')
    val xs = listOf(10, 20, 30, 20)
    val inList = xs.indexOf(20)
    val lastInList = xs.lastIndexOf(20)
    return "" + bySub + "|" + byChar + "|" + missing + "|" + lastSub + "|" + lastChar + "|" + inList +
        "|" + lastInList
}
