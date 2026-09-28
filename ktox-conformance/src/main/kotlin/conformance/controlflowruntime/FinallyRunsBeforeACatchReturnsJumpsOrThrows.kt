package conformance.controlflowruntime.finallyrunsbeforeacatchreturnsjumpsorthrows

var trail = ""

fun caught(): String {
    try {
        throw IllegalStateException("boom")
    } catch (e: IllegalStateException) {
        return "caught"
    } finally {
        trail += "a"
    }
}

fun rethrown(): String {
    var out = "none"
    try {
        try {
            throw IllegalStateException("inner")
        } catch (e: IllegalStateException) {
            throw IllegalArgumentException("wrapped")
        } finally {
            trail += "b"
        }
    } catch (e: IllegalArgumentException) {
        out = "outer"
    }
    return out
}

fun jumps(): String {
    var out = ""
    for (x in listOf(1, 2, 3)) {
        try {
            if (x == 2) throw IllegalStateException("skip")
            if (x == 3) throw IllegalArgumentException("stop")
            out += "$x"
        } catch (e: IllegalStateException) {
            continue
        } catch (e: IllegalArgumentException) {
            break
        } finally {
            trail += "c$x"
        }
    }
    return out
}

fun probe(): String {
    val a = caught()
    val b = rethrown()
    val c = jumps()
    val t = trail
    return "$a|$b|$c|$t"
}
