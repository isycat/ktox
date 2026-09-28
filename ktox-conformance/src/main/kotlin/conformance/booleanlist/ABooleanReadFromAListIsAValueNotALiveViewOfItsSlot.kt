package conformance.booleanlist.abooleanreadfromalistisavaluenotaliveviewofitsslot

fun probe(): String {
    val flags = mutableListOf(true, false)
    val first = flags[0]
    flags[0] = false
    return "" + (first == true) + "/" + (flags[0] == false)
}
