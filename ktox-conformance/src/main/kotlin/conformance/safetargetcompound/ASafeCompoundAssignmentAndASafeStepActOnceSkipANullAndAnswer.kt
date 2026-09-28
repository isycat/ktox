package conformance.safetargetcompound.asafecompoundassignmentandasafestepactonceskipanullandanswer

class H(var hp: Int)

class Tank {
    var stored: Int = 0
    var hp: Int
        get() = stored
        set(value) {
            stored = value
        }
}

var picks = 0
val shared = H(10)

fun pick(): H? {
    picks += 1
    return shared
}

fun probe(): String {
    val h: H? = H(5)
    val none: H? = null
    h?.hp++
    none?.hp++
    h?.hp += 10
    none?.hp += 10
    val old = h?.hp++
    val missing = none?.hp++
    pick()?.hp++
    pick()?.hp += 2
    val edge: H? = H(Int.MAX_VALUE)
    edge?.hp++
    val t: Tank? = Tank()
    t?.hp += 5
    val tOld = t?.hp++
    val tNone: Tank? = null
    tNone?.hp += 5
    return "${h?.hp}|${none?.hp}|$old|$missing|${shared.hp}|$picks|${edge?.hp}|${t?.hp}|$tOld|${tNone?.hp}"
}
