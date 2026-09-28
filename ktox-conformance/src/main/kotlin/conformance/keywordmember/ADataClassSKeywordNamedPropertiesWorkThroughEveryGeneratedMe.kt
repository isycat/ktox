package conformance.keywordmember.adataclassskeywordnamedpropertiesworkthrougheverygeneratedme

data class D(val end: Int, var then: Int) {
    fun bump(): Int {
        then += end
        return then
    }
}

fun probe(): String {
    val d = D(1, 2)
    val (a, b) = d
    val maybe: D? = d
    val safeEnd = maybe?.end ?: 0
    return "" + (d == D(1, 2)) + "," + d.copy(then = 5).then + "," + a + b + "," + d.bump() + "," + safeEnd
}
