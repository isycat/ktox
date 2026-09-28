package conformance.booleanlist.abooleanelementprintsaskotlinprintsit

fun probe(): String {
    val flags = mutableListOf(true, false)
    return "" + flags[0] + "," + flags[1]
}
