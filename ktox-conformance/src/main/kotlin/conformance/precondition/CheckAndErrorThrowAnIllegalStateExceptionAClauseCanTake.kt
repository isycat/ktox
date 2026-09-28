package conformance.precondition.checkanderrorthrowanillegalstateexceptionaclausecantake

fun probe(): String {
    return try {
        check(false) { "boom" }
        "no"
    } catch (e: IllegalStateException) {
        "ise"
    }
}
