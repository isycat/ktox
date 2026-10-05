package conformance.functionproperties.apropertysfunctionvalueiscalledbesideamethodofitsname

// A property holding a function and a method of the same name are two members: a call that takes the property's
// arguments calls the value it holds, and a call that takes the method's calls the method - from inside the class,
// from a lambda in it and from outside, whatever else the class declares under the name.
interface HasNext {
    fun next(): Int
}

class Counter(private val next: (Int) -> Int) : HasNext {
    private var at = 0

    override fun next(): Int = listOf(at).map { next(it) }.first().also { at = it }
}

class Stepper(private val step: (Int) -> Int) {
    fun step(): Int = step(1) + step(2)
}

class Labeller(val label: (Int) -> String) {
    fun label(text: String): String = label(text.length)
}

fun probe(): String {
    val counter = Counter { it + 5 }
    val first = counter.next()
    val second = counter.next()
    val labeller = Labeller { "#$it" }
    return "$first $second ${Stepper { it * 10 }.step()} ${labeller.label("abc")} ${labeller.label(7)}"
}
