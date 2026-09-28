package conformance.statementiifejuxtaposition.aguardafterthelastfieldstorerunsasitsownstatement

class Holder(val scriptFile: String, val functionName: String) {
    init {
        if (functionName == "") {
            error("unlowered ktFunction")
        }
    }
}

fun probe(): String {
    val h = Holder("file.lua", "fn")
    val guarded =
        try {
            Holder("file.lua", "")
            "unguarded"
        } catch (e: Exception) {
            "ok"
        }
    return h.functionName + "/" + guarded
}
