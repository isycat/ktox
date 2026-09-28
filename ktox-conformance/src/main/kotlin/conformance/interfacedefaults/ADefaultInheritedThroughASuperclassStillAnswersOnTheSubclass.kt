package conformance.interfacedefaults.adefaultinheritedthroughasuperclassstillanswersonthesubclass

interface Greeter {
    fun greet(): String = "hi"
}

open class Base : Greeter

class Sub : Base()

fun probe(): String = Sub().greet()
