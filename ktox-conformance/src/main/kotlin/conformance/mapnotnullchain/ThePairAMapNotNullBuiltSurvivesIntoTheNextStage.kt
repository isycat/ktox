package conformance.mapnotnullchain.thepairamapnotnullbuiltsurvivesintothenextstage

class Move(val power: Int)

val moves: Map<String, Move> = mapOf("tackle" to Move(40), "gust" to Move(40))

fun named(keys: List<String>): List<String> =
    keys
        .mapNotNull { k -> moves[k]?.let { k to it } }
        .map { (k, data) -> "$k:${data.power}" }

fun probe(): String = named(listOf("tackle", "missing", "gust")).joinToString(",")
