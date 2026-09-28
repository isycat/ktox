package conformance.mapputoperations.getvalueanswersthevalueaheldkeycarries

fun probe(): String {
    val m = mutableMapOf("a" to 1, "b" to 2)
    return "" + m.getValue("a") + "|" + m.getValue("b")
}
