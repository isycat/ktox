package conformance.derivedconstructor.anoargumentsupercallstillruns

open class Base {
    val tag: String = "base"
}

class Sub(val extra: String) : Base()

fun probe(): String = Sub("x").tag + "/" + Sub("x").extra
