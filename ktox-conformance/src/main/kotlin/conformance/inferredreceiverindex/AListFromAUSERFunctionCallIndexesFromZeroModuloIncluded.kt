package conformance.inferredreceiverindex.alistfromauserfunctioncallindexesfromzeromoduloincluded

fun roster(): List<String> = listOf("a", "b")

fun probe(): String {
    val players = roster()
    var out = ""
    for (tier in 1..3) {
        if (tier > 1) out += ","
        out += players[(tier - 1) % players.size]
    }
    return out
}
