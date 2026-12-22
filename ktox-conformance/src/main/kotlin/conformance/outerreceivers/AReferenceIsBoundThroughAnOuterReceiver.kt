package conformance.outerreceivers.areferenceisboundthroughanouterreceiver

class Tag(
    val label: String,
)

class Other(
    val n: Int,
)

fun Tag.shown(): String = "<$label>"

fun Tag.fromABlock(): String =
    Other(1).run {
        val f = ::shown
        f() + n
    }

class Meter {
    var total = 0

    fun add(n: Int) {
        total += n
    }

    fun fill(): Int {
        Other(6).run { listOf(n, 1).forEach(::add) }
        val o =
            object {
                fun go() = listOf(10).forEach(::add)
            }
        o.go()
        return total
    }
}

object Desk {
    fun stamp(s: String): String = "#$s"

    fun all(): String = Other(7).run { listOf("p", "q").map(::stamp).joinToString("") + n }
}

class Holder(
    val name: String,
) {
    fun own(): String = "own $name"

    private fun String.wrapped(): String = "$name[$this]"

    fun fromAnObject(): String {
        val o =
            object {
                fun ask(): String {
                    val f = this@Holder::own
                    return f()
                }
            }
        return o.ask() + "x".wrapped()
    }

    fun inABlock(): String =
        Other(2).run {
            val f = ::own
            f() + n + "y".wrapped()
        }
}

fun Holder.greeted(): String = "hi $name"

class Greeter(
    val name: String,
) {
    fun fromABlock(): String =
        Other(4).run {
            val f = ::hailed
            f() + n
        }

    fun fromAnObject(): String {
        val o =
            object {
                fun ask(): String {
                    val f = ::hailed
                    return f()
                }
            }
        return o.ask()
    }

    fun tagAll(): String = listOf("a", "b").map(::tagged).joinToString("")
}

fun Greeter.tagged(s: String): String = name + s

fun Greeter.hailed(): String = "hail $name"

fun probe(): String =
    Tag("a").run { Other(3).run { (::shown)() + n } } +
        Tag("b").fromABlock() + Holder("h").fromAnObject() + Holder("k").inABlock() +
        Greeter("g").fromABlock() + Greeter("o").fromAnObject() + Greeter("t").tagAll() +
        Holder("p").run { Other(5).run { (::greeted)() } } +
        Meter().fill() + Desk.all() + Holder("m").run { Other(8).run { (::own)() + n } }
