package conformance.outerreceivers.anobjectcallswhatitsenclosinginstanceholds

interface Asks {
    fun ask(): String
}

class Outer {
    val fn: (Int) -> String = { "f" + it }
    val name = "outer"

    fun make(): Asks =
        object : Asks {
            override fun ask(): String = fn(1) + name + shout()
        }
}

fun Outer.shout(): String = name + "!"

fun probe(): String = Outer().make().ask()
