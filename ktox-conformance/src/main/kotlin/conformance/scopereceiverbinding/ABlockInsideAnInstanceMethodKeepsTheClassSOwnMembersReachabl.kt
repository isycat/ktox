package conformance.scopereceiverbinding.ablockinsideaninstancemethodkeepstheclasssownmembersreachabl

class Box {
    var label = ""

    fun tag(s: String): String = "<" + s + ">"
}

class Scope {
    val items = mutableListOf<String>()

    fun add(s: String) {
        items.add(s)
    }
}

fun build(script: Scope.() -> Unit): Scope {
    val s = Scope()
    s.script()
    return s
}

class Owner(val prefix: String) {
    val stamp = "!"

    fun mark(s: String): String = prefix + s + stamp

    fun run(): String {
        val box = Box().apply { label = mark("applied") + tag("t") }
        val built =
            build {
                add(mark("one"))
                add(prefix + "two")
                this.add(stamp)
                items.add(mark(box.label))
            }
        return built.items.joinToString(",")
    }
}

fun probe(): String = Owner("p:").run()
