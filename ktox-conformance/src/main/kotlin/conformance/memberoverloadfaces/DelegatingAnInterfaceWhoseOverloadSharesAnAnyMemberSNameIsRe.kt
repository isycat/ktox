package conformance.memberoverloadfaces.delegatinganinterfacewhoseoverloadsharesananymembersnameisre

interface I {
    fun toString(prefix: String): String

    fun name(): String
}

class Impl : I {
    override fun toString(prefix: String): String = prefix + "?"

    override fun name(): String = "impl"
}

class W(d: I) : I by d

fun probe(): String = W(Impl()).toString("a") + " " + W(Impl()).name()
