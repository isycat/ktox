package conformance.supermemberdispatch.supercallpassesitsargumentsthroughinorder

open class Base {
    open fun describe(name: String, level: Int): String = "$name/$level"
}

class Sub : Base() {
    override fun describe(name: String, level: Int): String = "sub:" + super.describe(name, level + 1)
}

fun probe(): String = Sub().describe("axe", 4)
