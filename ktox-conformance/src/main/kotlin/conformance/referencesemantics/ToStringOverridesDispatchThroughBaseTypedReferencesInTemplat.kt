package conformance.referencesemantics.tostringoverridesdispatchthroughbasetypedreferencesintemplat

open class Animal {
    open fun sound(): String = "..."
}
class Dog : Animal() {
    override fun toString(): String = "Dog(${sound()})"
    override fun sound(): String = "Woof"
}
fun probe(): String {
    val a: Animal = Dog()
    return "$a"
}
