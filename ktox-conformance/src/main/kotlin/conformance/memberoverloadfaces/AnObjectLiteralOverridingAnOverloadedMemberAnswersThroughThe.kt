package conformance.memberoverloadfaces.anobjectliteraloverridinganoverloadedmemberanswersthroughthe

interface I {
    fun f(x: Int): String

    fun f(s: String): String

    fun both(): String = f(1) + "+" + f("d")
}

fun make(tag: String): I =
    object : I {
        override fun f(x: Int): String = tag + "-int:" + x

        override fun f(s: String): String = tag + "-str:" + s
    }

fun probe(): String {
    val o = make("o")
    return o.f(2) + " " + o.f("a") + " " + o.both()
}
