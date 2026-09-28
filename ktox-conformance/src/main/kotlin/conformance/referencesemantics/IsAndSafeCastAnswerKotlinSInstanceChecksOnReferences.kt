package conformance.referencesemantics.isandsafecastanswerkotlinsinstancechecksonreferences

open class Animal {
    open fun sound(): String = "..."
}
class Dog : Animal() {
    override fun sound(): String = "Woof"
    fun fetch(): String = "ball"
}
class Cat : Animal() {
    override fun sound(): String = "Meow"
}
fun probe(): String {
    val a: Animal = Dog()
    val c: Animal = Cat()
    val fetched = (a as Dog).fetch()
    val miss = c as? Dog
    return "${a is Dog},${c is Dog},${c !is Dog},$fetched,${miss == null}"
}
