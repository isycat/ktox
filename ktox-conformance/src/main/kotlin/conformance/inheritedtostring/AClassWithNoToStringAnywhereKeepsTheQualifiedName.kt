package conformance.inheritedtostring.aclasswithnotostringanywherekeepsthequalifiedname

open class Base

class Derived : Base()

// The class's qualified name; what follows the `@` is the JVM's identity hash, a different number every run.
fun probe(): String = Derived().toString().substringBefore('@')
