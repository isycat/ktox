package conformance.controlflowruntime.atrywithonlyafinallyrunsthefinallyoneveryexit

var trail = ""

fun work(fail: Boolean): Int {
    try {
        trail += "body;"
        if (fail) return 1
        trail += "after;"
    } finally {
        trail += "finally;"
    }
    return 2
}

fun risky(fail: Boolean): String {
    var out = "start"
    try {
        try {
            if (fail) throw IllegalStateException("boom")
            out += ":ok"
        } finally {
            out += ":cleanup"
        }
    } catch (e: IllegalStateException) {
        out += ":caught"
    }
    return out
}

fun probe(): String {
    val a = work(false)
    val b = work(true)
    return "$a,$b,$trail|" + risky(false) + "|" + risky(true)
}
