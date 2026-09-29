package conformance.memberoverloadfaces.delegatinganinterfaceforwardseveryoverload

interface I {
    fun toString(prefix: String): String

    fun name(): String

    fun size(of: Int): Int

    fun size(of: String): Int

    fun size(): Int
}

class Impl : I {
    override fun toString(prefix: String): String = prefix + "?"

    override fun name(): String = "impl"

    override fun size(of: Int): Int = of * 2

    override fun size(of: String): Int = of.length

    override fun size(): Int = 7

    override fun toString(): String = "Impl!"
}

class W(d: I) : I by d {
    override fun toString(): String = "W!"
}

fun describe(i: I): String = i.toString("a") + " " + i.name() + " " + i.size(4) + i.size("abc") + i.size() + " " + i.toString()

fun probe(): String = describe(W(Impl())) + "|" + describe(Impl()) + "|" + W(Impl()).size("xy")
