package conformance.interfacedefaults.adefaultwhosebodycallsanotherdefaultofthesameinterface

interface Chain {
    fun inner(): String = "a"

    fun outer(): String = inner() + "b"
}

class Takes : Chain

class Overrides : Chain {
    override fun inner(): String = "X"
}

fun probe(): String = Takes().outer() + "/" + Overrides().outer()
