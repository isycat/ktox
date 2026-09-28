package conformance.mapnotnullchain.akeythetabledoesnotcarryisdroppednotassertedon

class Move(val power: Int)

val moves: Map<String, Move> = mapOf("tackle" to Move(40), "growl" to Move(0))

fun damaging(keys: List<String>): List<String> =
    keys
        .mapNotNull { k -> moves[k]?.let { k to it } }
        .filter { (_, data) -> data.power > 0 }
        .map { (k) -> k }

fun probe(): String = damaging(listOf("tackle", "nosuchmove", "growl")).joinToString(",")
