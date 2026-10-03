package conformance.unitvalues.aunitnobodyreadsisnovalue

var log = ""

fun note(s: String) {
    log += s
}

fun probe(): String {
    val maybe: String? = "a"
    maybe?.let { note(it) }
    listOf("b", "c").forEach { note(it) }
    if (log.isNotEmpty()) note("d") else Unit
    run { note("e") }
    val f = { note("f") }
    f()
    return log
}
