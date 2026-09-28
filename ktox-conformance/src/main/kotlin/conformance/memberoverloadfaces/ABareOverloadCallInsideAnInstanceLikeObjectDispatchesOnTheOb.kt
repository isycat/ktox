package conformance.memberoverloadfaces.abareoverloadcallinsideaninstancelikeobjectdispatchesontheob

open class Base

object Inst : Base() {
    fun go(x: Int): String = "gi" + x

    fun go(s: String): String = "gs" + s

    fun both(): String = go(1) + go("a")
}

fun probe(): String = Inst.both() + " " + Inst.go(2)
