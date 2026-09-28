package conformance.numbers.integerdivisionandremainderhavenonegativezero

// An integer has no negative zero. lua's truncating division and fmod answer -0 for these, which LuaJIT prints as "-0".
fun probe(): String {
    val a = -1
    val b = 3
    val c = -4
    val d = 2
    val zero = 0
    val q = a / b
    val r = c % d
    val lq = -1L / 3L
    val lr = -4L % 2L
    val negated = -zero
    val min = Int.MIN_VALUE % -1
    return "$q|$r|$lq|$lr|$negated|$min|" + (a / b).toString() + "|" + listOf(q, r, negated) + "|" + (c % d) + "|" + mapOf("q" to q)
}
