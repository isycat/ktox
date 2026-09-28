package conformance.inheritedtostring.theinheritedtostringreachesastringtemplate

open class Base {
    override fun toString(): String = "base!"
}

class Derived : Base()

fun probe(): String = "v=${Derived()}"
