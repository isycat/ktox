package conformance.nullelement.amapholdsanentrywhosevalueisnull

fun probe(): String {
    val m = mapOf<String, String?>("k" to null, "j" to "v")
    return "${m.size}|${m.containsKey("k")}|${m["k"]}|${m["j"]}"
}
