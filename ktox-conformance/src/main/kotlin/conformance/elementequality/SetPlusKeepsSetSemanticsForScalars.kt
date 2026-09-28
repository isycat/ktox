package conformance.elementequality.setpluskeepssetsemanticsforscalars

fun probe(): String {
    val plusElement = (setOf(1) + 1).size
    val plusAll = (setOf(1) + listOf(1, 2)).size
    return "$plusElement/$plusAll"
}
