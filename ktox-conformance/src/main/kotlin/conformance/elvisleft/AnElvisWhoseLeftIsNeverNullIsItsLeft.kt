package conformance.elvisleft.anelviswhoseleftisnevernullisitsleft

// An elvis whose left side is never null - typed so, or smart-cast to it - is its left, and its right side never runs.
fun counted(log: MutableList<String>, s: String): String {
    log += s
    return s
}

fun table(): MutableMap<Int, String> = mutableMapOf(1 to "one")

@Suppress("USELESS_ELVIS")
fun probe(): String {
    val log = mutableListOf<String>()
    val a: String = "a"
    val b = a ?: counted(log, "never")
    val maybe: String? = if (log.isEmpty()) "m" else null
    val c = if (maybe != null) maybe ?: counted(log, "never2") else "none"
    val m = table() ?: mutableMapOf()
    m[2] = "two"
    return "$b $c ${m.size} ${m[2]} $log"
}
