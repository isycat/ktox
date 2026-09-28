package conformance.inheritedtostring.asubclassinheritsitsbasestostring

open class Base {
    override fun toString(): String = "base!"
}

class Derived : Base()

fun probe(): String = Derived().toString()
