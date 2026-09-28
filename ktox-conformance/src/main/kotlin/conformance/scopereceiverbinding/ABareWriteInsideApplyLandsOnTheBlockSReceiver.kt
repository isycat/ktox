package conformance.scopereceiverbinding.abarewriteinsideapplylandsontheblocksreceiver

class Box {
    var label = ""
}

fun top(): String {
    val a = Box().apply { label = "a" }
    val b = Box()
    b.apply { label = label + "b" }
    return a.label + b.label
}

class Owner {
    fun run(): String {
        val c = Box().apply { label = "c" }
        val d = Box()
        d.apply { label = label + "d" }
        return c.label + d.label
    }
}

fun probe(): String = top() + " " + Owner().run()
