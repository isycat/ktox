package conformance.booleanlist.booleansorderfalsebeforetrue

class Flag(val name: String, val on: Boolean)

fun probe(): String {
    val flags = listOf(Flag("a", true), Flag("b", false), Flag("c", true), Flag("d", false))
    val sorted = listOf(true, false, true).sorted()
    val descending = listOf(false, true, false).sortedDescending()
    return sorted.joinToString(",") + "|" + descending.joinToString(",") + "|" +
        flags.sortedBy { it.on }.joinToString("") { it.name } + "|" + flags.sortedByDescending { it.on }.joinToString("") { it.name } + "|" +
        flags.sortedWith(compareBy({ it.on }, { it.name })).joinToString("") { it.name } + "|" +
        listOf(true, false).max() + "," + listOf(true, false).min() + "," + true.compareTo(false) + "," + (false < true) + "," +
        maxOf(false, true) + "," + flags.maxBy { it.on }.name + "," + flags.minBy { it.on }.name
}
