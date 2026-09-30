package conformance.comparatorminmax.aminormaxoftwovaluesbyacomparer

data class Card(val rank: Int, val name: String)

fun probe(): String {
    val byLength = compareBy<String> { it.length }
    val longest = maxOf("aa", "b", byLength)
    val shortest = minOf("aa", "b", byLength)
    val plain = maxOf("a", "b")
    val numbers = maxOf(3, 9, 4)
    val byRank = compareBy<Card> { it.rank }
    val top = maxOf(Card(2, "two"), Card(7, "seven"), byRank)
    val low = minOf(Card(2, "two"), Card(7, "seven"), byRank)
    val reversedInts = maxOf(1, 2, compareByDescending { it })
    val three = maxOf("bb", "a", "ccc", byLength)
    val tie = maxOf("x", "y", byLength)
    return "" + longest + shortest + plain + numbers + top.name + low.name + reversedInts + three + tie
}
