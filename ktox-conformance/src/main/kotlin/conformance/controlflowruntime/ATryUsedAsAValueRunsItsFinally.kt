package conformance.controlflowruntime.atryusedasavaluerunsitsfinally

var trail = ""

fun parsed(s: String): Int {
    val n = try {
        if (s.isEmpty()) throw IllegalArgumentException("empty")
        s.length
    } catch (e: IllegalArgumentException) {
        -1
    } finally {
        trail += "f"
    }
    return n
}

fun escalated(): String {
    var out = "none"
    try {
        val n = try {
            throw IllegalStateException("inner")
        } catch (e: IllegalStateException) {
            throw IllegalArgumentException("outer")
        } finally {
            trail += "g"
        }
        out = "value $n"
    } catch (e: IllegalArgumentException) {
        out = "escalated"
    }
    return out
}

fun wrapped(): String = "<" + (try { "in" } finally { trail += "h" }) + ">"

fun probe(): String {
    val a = parsed("abc")
    val b = parsed("")
    val c = escalated()
    val w = wrapped()
    val t = trail
    return "$a|$b|$c|$w|$t"
}
