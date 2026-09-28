package conformance.keywordmember.aninterfaceskeywordnamedmembersaredeclareddefaultedandreache

interface Greeter {
    fun then(): String

    val end: Int

    fun until(x: Int): Int = x * 2
}

class G : Greeter {
    override fun then(): String = "hi"

    override val end: Int = 7
}

fun probe(): String {
    val g: Greeter = G()
    return g.then() + "|" + g.end + "|" + g.until(4)
}
