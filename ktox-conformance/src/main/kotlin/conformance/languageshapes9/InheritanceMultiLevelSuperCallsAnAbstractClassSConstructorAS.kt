package conformance.languageshapes9.inheritancemultilevelsupercallsanabstractclasssconstructoras

interface Greeter {
    fun name(): String

    fun greet(): String = "hello " + name()
}

abstract class Base(val id: Int) {
    open fun describe(): String = "base" + id

    protected fun tag(): String = "#" + id
}

open class Middle(id: Int) : Base(id), Greeter {
    override fun describe(): String = "middle(" + super.describe() + ")"

    override fun name(): String = "m" + id

    open val kind: String get() = "mid"
}

class Leaf(id: Int) : Middle(id) {
    override fun describe(): String = "leaf[" + super.describe() + "]" + tag()

    override fun greet(): String = super<Middle>.greet() + "!"

    override val kind: String get() = "leaf:" + super.kind
}

fun probe(): String {
    val l = Leaf(7)
    val asBase: Base = l
    val asGreeter: Greeter = l
    return l.describe() + "|" + asBase.describe() + "|" + asGreeter.greet() + "|" + l.kind + "|" + Middle(2).greet()
}
