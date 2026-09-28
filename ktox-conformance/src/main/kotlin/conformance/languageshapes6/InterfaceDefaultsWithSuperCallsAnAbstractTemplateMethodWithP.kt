package conformance.languageshapes6.interfacedefaultswithsupercallsanabstracttemplatemethodwithp

interface Greeter {
    fun greet(): String = "hi"
}

interface Namer {
    fun greet(): String = "name"
    fun tag(): String = "N"
}

class Both : Greeter, Namer {
    override fun greet(): String = super<Greeter>.greet() + "+" + super<Namer>.greet()
}

abstract class Report {
    protected abstract fun body(): String
    open fun title(): String = "report"
    fun render(): String = title() + ":" + body() + ":" + footer()
    private fun footer(): String = "end"
}

class Sales : Report() {
    override fun body(): String = "sales"
    override fun title(): String = "S-" + super.title()
}

open class Base {
    open fun who(): String = "base"
    fun call(): String = who()
}

class Derived : Base() {
    override fun who(): String = "derived+" + super.who()
}

fun probe(): String = Both().greet() + Both().tag() + "|" + Sales().render() + "|" + Derived().call() + Base().call()
