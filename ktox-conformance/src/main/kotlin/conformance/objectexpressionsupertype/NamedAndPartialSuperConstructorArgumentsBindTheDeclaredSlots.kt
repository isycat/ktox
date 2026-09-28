package conformance.objectexpressionsupertype.namedandpartialsuperconstructorargumentsbindthedeclaredslots

open class Effect(val wire: String, val turns: Int = 5)

fun probe(): String {
    val a = object : Effect(turns = 4, wire = "tailwind") {}
    val b = object : Effect("reflect") {}
    return "${a.wire}/${a.turns}/${b.wire}/${b.turns}"
}
