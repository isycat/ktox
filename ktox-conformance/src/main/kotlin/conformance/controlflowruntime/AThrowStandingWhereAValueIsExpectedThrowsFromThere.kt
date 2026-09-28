package conformance.controlflowruntime.athrowstandingwhereavalueisexpectedthrowsfromthere

fun fail(message: String): Nothing = throw IllegalStateException(message)

fun never(): Int = throw IllegalArgumentException("never")

class Gate(val ready: Boolean) {
    val broken: Int
        get() = throw IllegalStateException("broken")
}

fun branchCode(k: Int): Int {
    return when (k) {
        0 -> 1
        else -> throw IllegalArgumentException("k")
    }
}

fun bodyCode(k: Int): Int = when (k) {
    0 -> 2
    else -> throw IllegalArgumentException("k")
}

fun checked(ok: Boolean): Int {
    val v = if (ok) 3 else throw IllegalStateException("no")
    return v
}

fun orThrow(n: Int?): Int {
    val w = n ?: throw IllegalStateException("null")
    return w
}

fun viaFail(): Int = fail("h")

fun pickOrFail(k: Int): Int = when (k) {
    0 -> 5
    else -> fail("i")
}

fun probe(): String {
    var out = ""
    try { fail("a") } catch (e: IllegalStateException) { out += "a" }
    try { never() } catch (e: IllegalArgumentException) { out += "b" }
    try {
        val v = Gate(true).broken
        out += "$v"
    } catch (e: IllegalStateException) {
        out += "c"
    }
    out += "${branchCode(0)}"
    try { branchCode(1) } catch (e: IllegalArgumentException) { out += "d" }
    out += "${bodyCode(0)}"
    try { bodyCode(1) } catch (e: IllegalArgumentException) { out += "e" }
    out += "${checked(true)}"
    try { checked(false) } catch (e: IllegalStateException) { out += "f" }
    out += "${orThrow(4)}"
    try { orThrow(null) } catch (e: IllegalStateException) { out += "g" }
    try { viaFail() } catch (e: IllegalStateException) { out += "h" }
    out += "${pickOrFail(0)}"
    try { pickOrFail(1) } catch (e: IllegalStateException) { out += "i" }
    return out
}
