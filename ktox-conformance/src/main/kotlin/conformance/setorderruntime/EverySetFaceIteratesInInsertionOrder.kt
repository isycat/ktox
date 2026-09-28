package conformance.setorderruntime.everysetfaceiteratesininsertionorder

fun probe(): String {
    val lit = setOf("b", "a", "c").joinToString(",")
    val mut = mutableSetOf<String>()
    mut.add("b"); mut.add("a"); mut.add("c")
    val conv = listOf("b", "a", "c", "a").toSet().joinToString(",")
    var iter = ""
    for (s in setOf("z", "y", "x")) iter += s
    return lit + "/" + mut.joinToString(",") + "/" + conv + "/" + iter
}
