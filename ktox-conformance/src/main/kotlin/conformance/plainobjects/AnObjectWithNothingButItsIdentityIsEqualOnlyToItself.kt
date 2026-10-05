package conformance.plainobjects.anobjectwithnothingbutitsidentityisequalonlytoitself

// An `object {}` with no supertype and no member is the same sentinel `Any()` is: equal only to itself, and an Any.
// And `is Any` asks whether a value is there at all, of an Any? and of a String?, as an expression and as a branch.
private val NONE = object {}
private val OTHER = object {}

fun kind(value: Any?): String =
    when (value) {
        is Any -> "there"
        else -> "absent"
    }

fun probe(): String {
    val label: String? = if (NONE == OTHER) null else "label"
    val nothing: String? = null
    val held: Any? = NONE
    return listOf(
        NONE == NONE,
        NONE == OTHER,
        setOf(NONE, OTHER, NONE).size,
        mapOf(NONE to 1, OTHER to 2)[OTHER],
        held is Any,
        held !is Any,
        label is Any,
        nothing is Any,
        kind(NONE),
        kind(null),
        kind(3),
    ).toString()
}
