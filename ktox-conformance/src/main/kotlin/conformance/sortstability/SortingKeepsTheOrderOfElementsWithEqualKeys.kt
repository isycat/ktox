package conformance.sortstability.sortingkeepstheorderofelementswithequalkeys

fun probe(): String {
    val items = mutableListOf<String>()
    for (i in 1..40) items.add("" + (i % 4) + ":" + i)
    val byKey = items.sortedBy { it[0] }
    val byLength = items.sortedBy { it.length }
    val byKeyDesc = items.sortedByDescending { it[0] }
    return byKey.joinToString(",") + "|" + byLength.joinToString(",") + "|" + byKeyDesc.joinToString(",")
}
