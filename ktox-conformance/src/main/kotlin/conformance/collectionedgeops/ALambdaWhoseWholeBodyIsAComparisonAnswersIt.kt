package conformance.collectionedgeops.alambdawhosewholebodyisacomparisonanswersit

fun probe(): String {
    val items: List<Int?> = listOf(1, null, 3, null)
    return "" + items.count { it == null } + "|" + items.count { it != null }
}
