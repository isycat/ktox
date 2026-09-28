package conformance.propertydelegation.alateinitreadbeforeitsassignmentthrowswithnoaccessorrouting

class Late {
    lateinit var name: String
}

fun probe(): String {
    val late = Late()
    val before =
        try {
            late.name
        } catch (e: UninitializedPropertyAccessException) {
            e.message ?: "?"
        }
    late.name = "ann"
    return before + "|" + late.name
}
