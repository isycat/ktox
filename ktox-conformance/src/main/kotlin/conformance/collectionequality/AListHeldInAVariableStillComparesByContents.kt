package conformance.collectionequality.alistheldinavariablestillcomparesbycontents

fun probe(): String {
    val a: List<Int> = listOf(4, 5)
    val b: List<Int> = listOf(4, 5)
    return (a == b).toString()
}
