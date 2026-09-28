package conformance.memberoverloadfaces.abarereferencetoatoplevelfunctionbesideasamenamedmembertakes

fun f(x: Int): String = "top:" + x

class V {
    fun f(s: String): String = "mem:" + s

    fun own(): (Int) -> String = ::f

    fun ownMember(): (String) -> String = ::f
}

fun probe(): String = V().own()(1) + " " + V().ownMember()("a")
