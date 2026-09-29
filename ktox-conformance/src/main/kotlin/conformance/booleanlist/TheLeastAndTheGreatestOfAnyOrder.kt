package conformance.booleanlist.theleastandthegreatestofanyorder

class Card(val cost: Int, val name: String) : Comparable<Card> {
    override fun compareTo(other: Card): Int = cost - other.cost
}

fun probe(): String {
    val cards = listOf(Card(3, "c"), Card(1, "a"), Card(2, "b"), Card(1, "z"))
    val none = listOf<Card>()
    val thrown =
        try {
            none.maxBy { it.cost }.name
        } catch (e: NoSuchElementException) {
            "empty"
        }
    return cards.minOf { it.name } + cards.maxOf { it.name } + "," + cards.minBy { it.name }.cost + cards.maxBy { it.name }.cost + "," +
        cards.min().name + cards.max().name + "," + cards.minOf { it }.name + cards.maxOf { it }.name + "," +
        cards.minByOrNull { it.cost }?.name + cards.maxByOrNull { it.cost }?.name + "," + none.minOfOrNull { it.cost } + "," +
        cards.minOf { it.cost * 1.5 } + "," + cards.maxOf { it.cost.toLong() } + "," + thrown + "," +
        cards.sortedDescending().joinToString("") { it.name } + "," + listOf("b", "a", "c").max() + listOf("b", "a", "c").min()
}
