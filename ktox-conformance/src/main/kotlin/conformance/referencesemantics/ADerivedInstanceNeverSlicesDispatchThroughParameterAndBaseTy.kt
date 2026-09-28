package conformance.referencesemantics.aderivedinstanceneverslicesdispatchthroughparameterandbasety

open class Animal {
    open fun sound(): String = "..."
}
class Dog : Animal() {
    override fun sound(): String = "Woof"
}
fun heard(a: Animal): String = a.sound()
fun probe(): String {
    val a: Animal = Dog()
    return heard(Dog()) + "/" + a.sound()
}
