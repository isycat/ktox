package conformance.userinfixresolution.areceiverlambdabindsitsreceiverhoweverthecallerinvokesit

class Speaker(val name: String)

infix fun Speaker.says(line: String): String = name + ": " + line

class Scope {
    val items = mutableListOf<String>()
    val speaker = Speaker("io")

    fun add(s: String) {
        items.add(s)
    }
}

fun build(script: Scope.() -> Unit): Scope {
    val s = Scope()
    s.script()
    return s
}

fun buildToo(script: Scope.() -> Unit): Scope {
    val s = Scope()
    script(s)
    return s
}

fun probe(): String {
    val built =
        build {
            add("one")
            add(speaker says "two")
            this.add("three")
            items.add("four")
        }
    val again = buildToo { add("five") }
    return built.items.joinToString(",") + " " + again.items.joinToString(",")
}
