package conformance.sequencebuilders.aniteratorbuilderanswersitsyieldsonebyone

fun probe(): String {
    val it = iterator {
        yield("a")
        yield("b")
    }
    val walked = "" + it.next() + it.hasNext() + it.next() + it.hasNext()
    val again = iterator { yieldAll(listOf(1, 2, 3)) }.asSequence().toList()
    return walked + again
}
