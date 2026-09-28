package conformance.scopereceiverbinding.thefrontenddecidesbetweentheblocksreceiverandtheclasssownmem

class Row

fun Row.variant(condition: () -> Boolean): String = "row"

class Scope {
    val notes = mutableListOf<String>()

    fun add(s: String) {
        notes.add(s)
    }

    fun own(): String = "scope:" + notes.size
}

fun build(script: Scope.() -> Unit): Scope {
    val s = Scope()
    s.script()
    return s
}

abstract class Base {
    var takes = 0

    fun variant(condition: () -> Boolean) {
        if (condition()) takes++
    }
}

class Module : Base() {
    val built =
        build {
            add("a")
            variant { true }
            add("b")
        }
}

fun probe(): String {
    val m = Module()
    return "module:" + m.takes + " " + m.built.own()
}
