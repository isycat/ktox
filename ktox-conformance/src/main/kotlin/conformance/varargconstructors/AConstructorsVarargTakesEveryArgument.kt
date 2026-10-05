package conformance.varargconstructors.aconstructorsvarargtakeseveryargument

// A constructor's vararg takes every argument it is given, as a function's does: last or followed by a parameter
// given by name, through a spread, none at all, nulls among them, handed on to a superclass's constructor and from a
// secondary constructor.
open class Bag(vararg val items: Int) {
    constructor(label: String) : this(label.length, 0)

    fun describe(): String = "${items.size}:${items.toList()}"
}

class Tagged(vararg val parts: String, val sep: String = ",") {
    fun describe(): String = parts.joinToString(sep)
}

class Named(val name: String, vararg val values: String?) {
    fun describe(): String = "$name:${values.size}:${values.toList()}"
}

class Framed(vararg extra: Int) : Bag(1, *extra, 9)

class Spread(xs: IntArray) : Bag(*xs)

fun probe(): String {
    val arr = intArrayOf(4, 5)
    return listOf(
        Bag(3, 1, 2).describe(),
        Bag().describe(),
        Bag(*arr).describe(),
        Bag(0, *arr, 6).describe(),
        Bag("abc").describe(),
        Tagged("a", "b", sep = "-").describe(),
        Tagged("x").describe(),
        Named("p", null, "q", null).describe(),
        Named("e").describe(),
        Framed(7, 8).describe(),
        Framed().describe(),
        Spread(intArrayOf(2, 3)).describe(),
    ).joinToString("|")
}
