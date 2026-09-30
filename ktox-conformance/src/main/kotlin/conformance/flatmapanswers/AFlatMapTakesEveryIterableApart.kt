package conformance.flatmapanswers.aflatmaptakeseveryiterableapart

data class Group(val name: String, val members: Set<String>, val scores: Map<String, Int>)

fun probe(): String {
    val groups = listOf(Group("a", setOf("x", "y"), mapOf("x" to 1, "y" to 2)), Group("b", setOf("z"), mapOf("z" to 3)))
    val fromSets = groups.flatMap { it.members }
    val fromKeys = groups.flatMap { it.scores.keys }
    val fromValues = groups.flatMap { it.scores.values }
    val fromEntries = groups.flatMap { g -> g.scores.entries.map { g.name + ":" + it.key + "=" + it.value } }
    val setReceiver = setOf(1, 2).flatMap { listOf(it, it * 10) }
    val setToSet = setOf(1, 2).flatMap { setOf(it, 1) }
    val mapReceiver = mapOf(1 to "a", 2 to "b").flatMap { listOf(it.key, it.key) }
    val strings = listOf("ab", "c").flatMap { it.toList() }
    val sequences = sequenceOf(1, 2).flatMap { sequenceOf(it, -it) }.toList()
    val nested = listOf(listOf(1), listOf(2, 3)).flatMap { it }
    val emptyAnswers = listOf(1, 2, 3).flatMap { if (it == 2) listOf(it) else emptyList() }
    val collection: Collection<Int> = listOf(4, 5)
    val throughCollection = collection.flatMap { setOf(it) }
    return "" + fromSets + fromKeys + fromValues + fromEntries + setReceiver + setToSet + mapReceiver + strings +
        sequences + nested + emptyAnswers + throughCollection + fromSets.size + setToSet.size
}
