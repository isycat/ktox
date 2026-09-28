package conformance.precondition.failuresthrowthekotlintypewiththekotlinmessage

fun face(block: () -> Unit): String =
    try {
        block()
        "no throw"
    } catch (e: IllegalArgumentException) {
        "IllegalArgumentException:${e.message}"
    } catch (e: IllegalStateException) {
        "IllegalStateException:${e.message}"
    }

fun probe(): String {
    val a = face { require(1 > 2) }
    val b = face { check(false) { "too " + "many" } }
    return a + "/" + b
}
