package conformance.rangeandsetshape.filterandtakeoverasetansweralistandplusstillkeepsthesetaset

fun probe(): String {
    val s = setOf(3, 1, 2)
    val kept = s.filter { it > 1 }
    val two = s.take(2)
    val withDuplicate = s.filter { true } + 3
    val stillSet = s + 3
    return kept.joinToString(",") + "|" + two.joinToString(",") + "|" + withDuplicate.size + "|" +
        stillSet.size
}
