package conformance.errorcall.errorthrowsanillegalstateexceptionaclausecantake

fun probe(): String {
    return try {
        error("boom")
        "no"
    } catch (e: IllegalStateException) {
        "ise"
    }
}
