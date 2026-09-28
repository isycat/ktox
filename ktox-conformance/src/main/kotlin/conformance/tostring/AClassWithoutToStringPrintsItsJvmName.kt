package conformance.tostring.aclasswithouttostringprintsitsjvmname

// A class no toString in its hierarchy overrides prints its JVM name and an identity hash; the part before the `@`
// is Kotlin's to decide: the qualified name, a nested class's joined to its outer class's with `$`.
open class Plain

class Child : Plain()

class Outer {
    class Nested

    inner class Inner
}

fun name(value: Any): String = value.toString().substringBefore('@')

fun probe(): String = name(Plain()) + "|" + name(Child()) + "|" + name(Outer.Nested()) + "|" + name(Outer().Inner())
