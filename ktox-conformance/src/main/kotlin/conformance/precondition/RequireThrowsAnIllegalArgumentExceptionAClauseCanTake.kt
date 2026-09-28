package conformance.precondition.requirethrowsanillegalargumentexceptionaclausecantake

fun probe(): String {
    return try {
        require(false) { "bad" }
        "no"
    } catch (e: IllegalArgumentException) {
        "iae"
    }
}
