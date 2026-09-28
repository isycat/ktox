package conformance.precondition.afailingcheckmessagelambdaisevaluated

var built = 0

fun probe(): String =
    try {
        check(false) {
            built += 1
            "boom $built"
        }
        "no throw"
    } catch (e: IllegalStateException) {
        "built:$built"
    }
