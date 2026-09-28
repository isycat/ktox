package conformance.loadorder.loadtimecodereadsdeclarationsfurtherdownthefile

object Opening {
    val stage = Stage.START
    val label = Labels.name + ":" + stage.name + ":" + firstStage()
}

val DEFAULT_STAGE = Stage.END

class Hero : Unit2("hero")

fun firstStage(): String = Stage.values().first().name + Labels.name.length

object Labels {
    val name = "opening"
}

open class Unit2(val kind: String)

enum class Stage { START, END }

fun probe(): String = Opening.label + "|" + Stage.END.ordinal + "|" + DEFAULT_STAGE.name + "|" + Hero().kind
