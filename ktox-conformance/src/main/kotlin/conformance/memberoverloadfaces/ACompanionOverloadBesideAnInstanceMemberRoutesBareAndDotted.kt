package conformance.memberoverloadfaces.acompanionoverloadbesideaninstancememberroutesbareanddotted

class C {
    fun f(x: Int): String = "inst:" + x

    fun go(): String = f("a") + " " + f(1)

    companion object {
        fun f(x: String): String = "comp:" + x

        fun pair(): String = f("p") + " " + C().f(3)
    }
}

fun probe(): String = C().go() + " " + C.f("z") + " " + C.pair()
