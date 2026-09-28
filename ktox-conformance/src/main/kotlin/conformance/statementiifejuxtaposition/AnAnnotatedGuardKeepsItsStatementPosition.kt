package conformance.statementiifejuxtaposition.anannotatedguardkeepsitsstatementposition

class Holder(val scriptFile: String, val functionName: String) {
    init {
        @Suppress("SENSELESS_COMPARISON")
        if (scriptFile == null || functionName == null) {
            error("unlowered ktFunction")
        }
    }
}

fun probe(): String {
    val h = Holder("file.lua", "fn")
    return h.functionName
}
