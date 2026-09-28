package conformance.scopefunctionreceiver.applyandalsoonareceiverspelledliketheirparameteranswerthatre

class Step {
    var sound: String = ""
}

infix fun Step.sound(handle: String): Step = apply { sound = handle }

fun Step.loud(): Step = also { it.sound = it.sound + "!" }

fun probe(): String {
    val a = (Step() sound "boom").loud().sound
    val b = listOf(Step()).map { it.also { it.sound = "y" } }.first().sound
    return "$a|$b"
}
