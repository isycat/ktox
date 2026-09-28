package conformance.languageshapes5.aninterfacewithapropertyandadefaultanabstractclasswithaprote

interface Named {
    val name: String

    fun greet(): String = "hi " + name
}

abstract class Animal(override val name: String, protected val legs: Int) : Named {
    abstract fun sound(): String

    open fun describe(): String = name + " says " + sound() + " on " + legs + " legs"
}

class Dog(name: String) : Animal(name, 4) {
    override fun sound() = "woof"

    override fun describe(): String = super.describe() + "!"
}

class Bird : Animal("tweety", 2) {
    override fun sound() = "tweet"

    override fun greet(): String = super.greet().uppercase()
}

fun probe(): String {
    val zoo: List<Animal> = listOf(Dog("rex"), Bird())
    return zoo.joinToString("|") { it.describe() } + "|" + zoo.joinToString("|") { it.greet() } + "|" + zoo.map { it.name.length }.sum()
}
