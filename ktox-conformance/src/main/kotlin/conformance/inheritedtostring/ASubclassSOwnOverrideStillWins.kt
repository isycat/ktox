package conformance.inheritedtostring.asubclasssownoverridestillwins

open class Base {
    override fun toString(): String = "base!"
}

class Derived : Base() {
    override fun toString(): String = "derived!"
}

fun probe(): String = Derived().toString()
