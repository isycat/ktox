package conformance.rangeandsetshape.filtertakedropandreversedoverarangeansweralist

fun probe(): String {
    val evens = (1..6).filter { it % 2 == 0 }
    val firstTwo = (1..6).take(2)
    val afterThree = (1..6).drop(3)
    val backwards = (1..4).reversed()
    return evens.joinToString(",") + "|" + firstTwo.joinToString(",") + "|" +
        afterThree.joinToString(",") + "|" + backwards.joinToString(",")
}
