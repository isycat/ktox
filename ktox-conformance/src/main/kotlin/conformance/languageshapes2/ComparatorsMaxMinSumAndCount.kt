package conformance.languageshapes2.comparatorsmaxminsumandcount

data class Item(val name: String, val qty: Int = 1)

fun probe(): String {
    val items = listOf(Item("b", 2), Item("a", 2), Item("c", 1))
    val ordered = items.sortedWith(compareBy({ it.qty }, { it.name })).joinToString(",") { it.name }
    val desc = items.sortedByDescending { it.name }.joinToString(",") { it.name }
    val most = items.maxByOrNull { it.qty }?.name
    val least = items.minByOrNull { it.name }?.name
    return ordered + "|" + desc + "|" + most + "|" + least + "|" + items.sumOf { it.qty } + "|" + items.count { it.qty > 1 }
}
