package conformance.memberoverloadfaces.abarereferenceinsideaninstancelikeobjectforwardswiththeobjec

open class Base

object Inst : Base() {
    fun go(x: Int): String = "ig" + x

    fun ref(): (Int) -> String = ::go
}

fun probe(): String = Inst.ref()(1) + " " + Inst.go(2)
